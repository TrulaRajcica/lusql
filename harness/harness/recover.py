"""Oporavak trajne memorije harnessa: dijagnoza i, uz ljudsku potvrdu, popravak iz checkpointa i Gita.

Trajna memorija je ono što nova sesija čita da bi znala gdje je stala (odluka 005):
state/state.json + state/checkpoints/, state/plan.json + PLAN.md, LOG.md + state/log.sha256.

    python -m harness.recover                 # samo dijagnoza (ništa ne mijenja); izlaz 0 = zdravo, 1 = nalazi
    python -m harness.recover --apply         # popravak uz potvrdu [d/N]; izlaz 0 = popravljeno, 2 = odbijeno
    python -m harness.recover --apply --yes   # bez pitanja (npr. u probi na kopiji repozitorija)

Što se popravlja i odakle:
- ostaci prekinutog atomskog zapisa (*.tmp) → brišu se (prava datoteka nikad nije zamijenjena);
- state.json nedostaje, ne parsira se ili se razlikuje od svog checkpointa → vraća se zadnji ispravni checkpoint;
- prekid između zapisa state.json i checkpointa (stanje je točno jednu verziju ispred) → dopisuje se checkpoint;
- PLAN.md se razlikuje od onoga što harness generira iz plan.json i stanja → generira se ponovno;
- plan.json se ne parsira → vraća se verzija iz HEAD-a, ako je ispravna;
- LOG.md ne odgovara zapisanom hashu → vraća se iz HEAD-a **samo ako** HEAD-ova verzija ima točno taj hash
  (dakle mijenjan je nakon zadnjeg upisa harnessa). Inače je to ljudska odluka i alat odbija popravak.

Prije svake izmjene pokvarene datoteke se kopiraju u state/recovery/<vrijeme>/ (dokaz se ne gubi), a nakon
popravka u LOG.md ide upis OPORAVAK s popisom radnji. Prekinuti korak (status in_progress) nije šteta:
nastavlja se ponovnim /lusql-step, a step_start vraća resumed_after_failure.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import subprocess
import sys
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from .gate import Gate, count_tests, ignored_test_files
from .logbook import LogEntry, Logbook, LogTamperedError
from .plan import Plan, PlanStore, check_steps, render_markdown
from .state import HarnessState, StateStore, _atomic_write

SEVERITY_ORDER = {"info": 0, "warn": 1, "error": 2}
ACTION_ORDER = ["remove_tmp", "restore_log_from_git", "restore_plan_from_git", "write_missing_checkpoint",
                "restore_state_from_checkpoint", "regenerate_plan_md"]


@dataclass
class Finding:
    code: str
    severity: str            # info | warn | error
    message: str
    action: str | None = None
    detail: dict | None = None

    def to_json(self) -> dict:
        return {"code": self.code, "severity": self.severity, "message": self.message, "action": self.action,
                "detail": self.detail or {}}


class RecoveryRefused(RuntimeError):
    pass


def _git_show(root: Path, rel: str) -> str | None:
    try:
        r = subprocess.run(["git", "-C", str(root), "show", f"HEAD:{rel}"], capture_output=True, timeout=20)
    except (OSError, subprocess.TimeoutExpired):
        return None
    return r.stdout.decode("utf-8") if r.returncode == 0 else None


def _sha(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _load_json(path: Path) -> tuple[dict | None, str | None]:
    try:
        return json.loads(path.read_text(encoding="utf-8")), None
    except FileNotFoundError:
        return None, "ne postoji"
    except (OSError, ValueError) as e:
        return None, f"ne parsira se ({type(e).__name__})"


def _state_from(data: dict) -> tuple[HarnessState | None, str | None]:
    try:
        return HarnessState.from_json(data), None
    except (TypeError, ValueError, KeyError) as e:
        return None, f"ne odgovara shemi ({type(e).__name__}: {e})"


def _plan_from(data: dict) -> tuple[Plan | None, str | None]:
    try:
        plan = Plan(data["version"], data["phases"], data["steps"], data.get("history", []))
        check_steps(plan.steps, plan.phases)
        return plan, None
    except Exception as e:                                          # noqa: BLE001 — svaka greška = neispravan plan
        return None, f"ne odgovara shemi ({type(e).__name__}: {e})"


def latest_valid_checkpoint(store: StateStore) -> tuple[int | None, dict | None]:
    for v in reversed(store.checkpoint_versions()):
        data, err = _load_json(store.checkpoints / f"v{v:05d}.json")
        if data is not None and _state_from(data)[0] is not None and data.get("version") == v:
            return v, data
    return None, None


def diagnose(root: Path) -> list[Finding]:
    root = Path(root)
    sd = root / "state"
    store = StateStore(sd)
    logbook = Logbook(root / "LOG.md", sd / "log.sha256")
    out: list[Finding] = []

    # 1. ostaci prekinutog atomskog zapisa
    tmps = sorted(p.relative_to(root).as_posix() for p in list(sd.glob("*.tmp")) + list(store.checkpoints.glob("*.tmp")))
    if tmps:
        out.append(Finding("tmp_leftover", "warn", f"ostaci prekinutog zapisa: {', '.join(tmps)}", "remove_tmp",
                           {"files": tmps}))

    # 2. LOG
    try:
        logbook.verify()
    except LogTamperedError as e:
        recorded = sd.joinpath("log.sha256").read_text().strip() if (sd / "log.sha256").exists() else None
        head = _git_show(root, "LOG.md")
        if recorded and head is not None and _sha(head) == recorded:
            out.append(Finding("log_tampered", "error", f"{e}; verzija iz HEAD-a ima zapisani hash",
                               "restore_log_from_git"))
        else:
            out.append(Finding("log_tampered", "error",
                               f"{e}; nijedna poznata verzija nema zapisani hash — ljudska odluka "
                               "(usporedi `git diff -- LOG.md`)"))

    # 3. plan
    plan = None
    pdata, perr = _load_json(sd / "plan.json")
    if pdata is not None:
        plan, perr = _plan_from(pdata)
    if plan is None and perr != "ne postoji":
        head = _git_show(root, "state/plan.json")
        head_plan = _plan_from(json.loads(head))[0] if head and _is_json(head) else None
        if head_plan is not None:
            out.append(Finding("plan_invalid", "error", f"state/plan.json {perr}; HEAD ima ispravan plan "
                               f"v{head_plan.version}", "restore_plan_from_git"))
            plan = head_plan
        else:
            out.append(Finding("plan_invalid", "error", f"state/plan.json {perr}; ni HEAD nema ispravan plan"))

    # 4. checkpointi
    versions = store.checkpoint_versions()
    v_ok, cp = latest_valid_checkpoint(store)
    if versions and versions != list(range(versions[0], versions[-1] + 1)):
        missing = sorted(set(range(versions[0], versions[-1] + 1)) - set(versions))
        out.append(Finding("checkpoint_gap", "warn", f"nedostaju checkpointi: {missing[:10]}"
                           f"{' …' if len(missing) > 10 else ''}", None, {"missing": missing}))
    if versions and v_ok != versions[-1]:
        out.append(Finding("checkpoint_invalid", "warn",
                           f"zadnji checkpoint v{versions[-1]} nije ispravan; zadnji ispravan je v{v_ok}"))

    # 5. stanje
    state = None
    sdata, serr = _load_json(store.path)
    if sdata is not None:
        state, serr = _state_from(sdata)
    if state is None:
        if serr == "ne postoji" and not versions:
            return out                                               # nov projekt: nema što oporaviti
        if v_ok is not None:
            out.append(Finding("state_invalid", "error", f"state/state.json {serr}; vraća se checkpoint v{v_ok}",
                               "restore_state_from_checkpoint", {"version": v_ok}))
            state = HarnessState.from_json(cp)
        else:
            out.append(Finding("state_invalid", "error", f"state/state.json {serr} i nema ispravnog checkpointa"))
    elif v_ok is not None and state.version == v_ok + 1:
        out.append(Finding("checkpoint_missing", "warn",
                           f"stanje v{state.version} nema checkpoint (prekid između dva zapisa); dopisuje se",
                           "write_missing_checkpoint", {"version": state.version}))
    elif v_ok is not None and (state.version != v_ok or sdata != cp):
        why = (f"verzija v{state.version}, a zadnji checkpoint v{v_ok}" if state.version != v_ok
               else "sadržaj se razlikuje od checkpointa iste verzije")
        out.append(Finding("state_mismatch", "error", f"state/state.json mijenjan izvan harnessa ({why}); "
                           f"vraća se checkpoint v{v_ok}", "restore_state_from_checkpoint", {"version": v_ok}))
        state = HarnessState.from_json(cp)
    elif v_ok is None and versions == []:
        out.append(Finding("no_checkpoints", "warn", "stanje postoji, ali nema nijednog checkpointa"))

    # 6. dosljednost stanja i plana
    if state is not None and plan is not None:
        unknown = sorted(set(state.steps) - plan.step_ids())
        if unknown:
            out.append(Finding("state_unknown_steps", "error", f"stanje ima korake kojih nema u planu: {unknown}"))
        cur = state.current_step
        if cur:
            st = state.steps.get(cur)
            if st is not None and st.status == "in_progress":
                out.append(Finding("step_interrupted", "info",
                                   f"korak {cur} je prekinut usred rada (pokušaj {st.attempts}); nastavak: "
                                   f"/lusql-step {cur} — step_start vraća resumed_after_failure"))
            else:
                out.append(Finding("current_step_stale", "warn",
                                   f"current_step={cur}, a korak nije u tijeku ({st.status if st else 'nema ga'})"))
        expected = render_markdown(plan, state)
        actual = (root / "PLAN.md").read_text(encoding="utf-8") if (root / "PLAN.md").exists() else None
        if actual != expected:
            out.append(Finding("plan_md_stale", "warn", "PLAN.md se razlikuje od generiranog iz plan.json i stanja",
                               "regenerate_plan_md"))
    return out


def _is_json(text: str) -> bool:
    try:
        json.loads(text)
        return True
    except ValueError:
        return False


def blocking(findings: list[Finding]) -> list[Finding]:
    """Nalazi koje alat ne smije sam riješiti (greška bez radnje)."""
    return [f for f in findings if f.severity == "error" and not f.action]


def apply(root: Path, findings: list[Finding], *, by: str = "čovjek (harness.recover)",
          now: datetime | None = None) -> dict:
    root = Path(root)
    if blocking(findings):
        raise RecoveryRefused("; ".join(f.message for f in blocking(findings)))
    actions = sorted({f.action for f in findings if f.action}, key=ACTION_ORDER.index)
    if not actions:
        return {"actions": [], "backup": None}
    now = now or datetime.now(timezone.utc)
    sd = root / "state"
    store = StateStore(sd)
    backup = sd / "recovery" / now.strftime("%Y%m%dT%H%M%SZ")
    backup.mkdir(parents=True, exist_ok=True)

    def keep(rel: str) -> None:
        src = root / rel
        if src.exists():
            dst = backup / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)

    done: list[str] = []
    by_action = {f.action: f for f in findings if f.action}
    for a in actions:
        f = by_action[a]
        if a == "remove_tmp":
            for rel in f.detail["files"]:
                keep(rel)
                (root / rel).unlink(missing_ok=True)
            done.append(f"obrisani ostaci prekinutog zapisa: {', '.join(f.detail['files'])}")
        elif a == "restore_log_from_git":
            keep("LOG.md")
            (root / "LOG.md").write_text(_git_show(root, "LOG.md"), encoding="utf-8")
            Logbook(root / "LOG.md", sd / "log.sha256").verify()
            done.append("LOG.md vraćen iz HEAD-a (ima zapisani hash)")
        elif a == "restore_plan_from_git":
            keep("state/plan.json")
            _atomic_write(sd / "plan.json", _git_show(root, "state/plan.json"))
            done.append("state/plan.json vraćen iz HEAD-a")
        elif a == "write_missing_checkpoint":
            v = f.detail["version"]
            _atomic_write(store.checkpoints / f"v{v:05d}.json", store.path.read_text(encoding="utf-8"))
            done.append(f"dopisan checkpoint v{v} iz state.json")
        elif a == "restore_state_from_checkpoint":
            v = f.detail["version"]
            keep("state/state.json")
            _atomic_write(store.path, (store.checkpoints / f"v{v:05d}.json").read_text(encoding="utf-8"))
            done.append(f"state/state.json vraćen iz checkpointa v{v}")
        elif a == "regenerate_plan_md":
            keep("PLAN.md")
            plans = PlanStore(sd, root / "PLAN.md")
            (root / "PLAN.md").write_text(render_markdown(plans.load(), store.load()), encoding="utf-8")
            done.append("PLAN.md generiran iz plan.json i stanja")

    Logbook(root / "LOG.md", sd / "log.sha256").append(LogEntry(
        step_id="OPORAVAK", title="Oporavak trajne memorije (harness.recover)", agent=by, model="—",
        outcome="INFO", notes="; ".join(done) + f". Pokvarene datoteke sačuvane u "
                                                f"{backup.relative_to(root).as_posix()}/."), now=now)
    return {"actions": done, "backup": backup.relative_to(root).as_posix()}


def accept_tests(root: Path, reason: str, *, gate=None, confirm=lambda old, new: True,
                 by: str = "čovjek (harness.recover --accept-tests)", now: datetime | None = None) -> dict:
    """Ljudska odluka: spusti bazu čuvara testova na ono što cijeli build stvarno izvrši.

    Agent to ne može: alat nije MCP alat, pokreće ga čovjek iz terminala. Broj se ne unosi ručno nego se
    mjeri: alat sam pokreće `cleanTest build`, a bazu mijenja samo ako je build zelen, trajna memorija zdrava,
    nijedan korak nije u tijeku i nema testova u datotekama koje Git ignorira. Upis u LOG je ODLUKA s razlogom."""
    root = Path(root)
    if not reason.strip():
        raise RecoveryRefused("razlog je obavezan (ide u LOG)")
    bad = [f for f in diagnose(root) if f.severity != "info"]
    if bad:
        raise RecoveryRefused("trajna memorija nije zdrava; prvo python -m harness.recover --apply")
    store = StateStore(root / "state")
    state = store.load()
    if state.current_step:
        raise RecoveryRefused(f"korak {state.current_step} je u tijeku; baza se mijenja samo između koraka")
    ignored = ignored_test_files(root)
    if ignored:
        raise RecoveryRefused("testovi u datotekama koje Git ignorira bi se brojali: " + ", ".join(ignored[:5]))
    r = (gate or Gate(root / "engine", timeout_s=900)).run("build")
    if not r.passed:
        raise RecoveryRefused("build nije zelen; baza se ne mijenja nad crvenim buildom")
    counts = count_tests(root / "engine")
    if counts is None:
        raise RecoveryRefused("build nije ostavio rezultate testova (JUnit XML)")
    old, new = (state.tests_executed, state.tests_skipped), counts
    if new[0] >= old[0] and new[1] <= old[1]:
        return {"changed": False, "old": old, "new": new}
    if not confirm(old, new):
        return {"changed": False, "old": old, "new": new, "refused": True}
    state.tests_executed, state.tests_skipped = new
    store.save(state, expected_version=state.version, by=by, reason=f"baza testova {old} -> {new}: {reason}")
    Logbook(root / "LOG.md", root / "state" / "log.sha256").append(LogEntry(
        step_id="ODLUKA", title="Čuvar testova: baza spuštena uz ljudsku odluku", agent=by, model="—",
        outcome="INFO", test_command="./gradlew cleanTest build", test_result=f"zeleno ({r.duration_s:.1f}s)",
        notes=f"izvršeni testovi {old[0]} → {new[0]}, preskočeni {old[1]} → {new[1]}. Razlog: {reason}"), now=now)
    return {"changed": True, "old": old, "new": new}


def _print(findings: list[Finding]) -> None:
    if not findings:
        print("Trajna memorija je zdrava: stanje = zadnji checkpoint, LOG odgovara hashu, PLAN.md je svjež.")
        return
    for f in sorted(findings, key=lambda f: -SEVERITY_ORDER[f.severity]):
        act = f"  → {f.action}" if f.action else ("  → ljudska odluka" if f.severity == "error" else "")
        print(f"[{f.severity.upper():5}] {f.code}: {f.message}{act}")


def main(argv: list[str] | None = None, input_fn=input) -> int:
    ap = argparse.ArgumentParser(prog="python -m harness.recover", description=__doc__.splitlines()[0])
    ap.add_argument("--root", default=None)
    ap.add_argument("--apply", action="store_true", help="primijeni popravke (uz potvrdu)")
    ap.add_argument("--yes", action="store_true", help="ne pitaj za potvrdu")
    ap.add_argument("--json", action="store_true", help="nalazi kao JSON")
    ap.add_argument("--accept-tests", metavar="RAZLOG",
                    help="ljudska odluka: spusti bazu čuvara testova na izmjereni broj (pokreće cijeli build)")
    a = ap.parse_args(argv)
    root = Path(a.root).resolve() if a.root else Path(__file__).resolve().parents[2]
    if a.accept_tests is not None:
        def confirm(old, new):
            print(f"Baza čuvara testova: izvršeni {old[0]} → {new[0]}, preskočeni {old[1]} → {new[1]}.")
            if a.yes:
                return True
            try:
                return input_fn("Spustiti bazu? [d/N] ").strip().lower() in ("d", "da", "y", "yes")
            except EOFError:
                return False
        try:
            res = accept_tests(root, a.accept_tests, confirm=confirm)
        except RecoveryRefused as e:
            print(f"Odbijeno: {e}", file=sys.stderr)
            return 2
        if res["changed"]:
            print("Baza spuštena, upis ODLUKA je u LOG.md.")
            return 0
        print("Ništa nije promijenjeno." if res.get("refused") else
              f"Baza nije pala ({res['old']} → {res['new']}); ništa za odobriti.")
        return 2 if res.get("refused") else 0
    findings = diagnose(root)
    if a.json:
        print(json.dumps([f.to_json() for f in findings], ensure_ascii=False, indent=2))
    else:
        _print(findings)
    needs_fix = [f for f in findings if f.severity != "info"]
    if not a.apply:
        return 1 if needs_fix else 0
    if blocking(findings):
        print("Oporavak odbijen: postoje nalazi koje mora riješiti čovjek.", file=sys.stderr)
        return 2
    if not any(f.action for f in findings):
        return 0
    if not a.yes:
        try:
            ok = input_fn("Primijeniti popravke? [d/N] ").strip().lower() in ("d", "da", "y", "yes")
        except EOFError:
            ok = False
        if not ok:
            print("Ništa nije promijenjeno.")
            return 2
    res = apply(root, findings)
    for line in res["actions"]:
        print(f"  ✓ {line}")
    print(f"Sigurnosna kopija: {res['backup']}/")
    after = [f for f in diagnose(root) if f.severity != "info"]
    _print(after)
    return 0 if not after else 2


if __name__ == "__main__":
    raise SystemExit(main())
