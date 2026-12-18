"""Kontinuirana provjera (CI) projekta lusql — ista skripta lokalno, u pre-commit hooku i u GitHub Actions.

Provjere su offline, deterministične i idempotentne: ne zovu model, ne troše API, ne mijenjaju ni jednu
praćenu datoteku (pokreni dvaput zaredom → isti ishod, `git status` nepromijenjen).

  python -m harness.ci                 # sve provjere (puni CI, noćni raspored)
  python -m harness.ci --fast          # bez Gradlea (pre-commit)
  python -m harness.ci --only log,plan # samo navedene
  python -m harness.ci --json out.json # i strojni izvještaj (izvan repoa)

Izlazni kod: 0 = sve prošlo, 1 = barem jedna provjera pala, 2 = pogrešna upotreba.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

from .evals import SuiteError, load_results, load_suite, thresholds
from .logbook import Logbook, LogTamperedError
from .plan import PlanError, PlanStore, check_steps
from .state import StateStore
from .trace import line_hash, verify_chain

REPO = Path(__file__).resolve().parents[2]

# Sigurnosna konfiguracija koja mora postojati (spec: HITL, tajne, nema pusha, nema rm -rf).
REQUIRED_DENY = ("Read(./.env)", "Edit(./.env)", "WebFetch", "Bash(git push*)", "Bash(rm -rf*)")
REQUIRED_ASK = ("mcp__lusql-harness__plan_save", "mcp__lusql-harness__step_retry",
                "mcp__lusql-harness__phase_complete")
REQUIRED_HOOKS = ("PreToolUse", "PostToolUse", "SubagentStart", "SubagentStop", "SessionStart", "Stop")
HOOK_WRAPPER = "harness/bin/hook"           # G5: omotač koji svaku grešku pokretanja pretvara u izlazni kod 2
STOP_HOOKS = ("Stop", "SubagentStop")       # izlaz 2 tu blokira zaustavljanje, pa bez "|| exit 2" (petlja)
SECRET_PATTERNS = (re.compile(r"sk-ant-[A-Za-z0-9_\-]{20,}"), re.compile(r"ANTHROPIC_API_KEY\s*=\s*\S{8,}"))


class CheckFailed(Exception):
    pass


@dataclass
class Check:
    name: str
    about: str
    fn: Callable[[Path], str]
    slow: bool = False


# --- provjere --------------------------------------------------------------

def check_log(root: Path) -> str:
    try:
        Logbook(root / "LOG.md", root / "state" / "log.sha256").verify()
    except LogTamperedError as e:
        raise CheckFailed(str(e)) from e
    n = (root / "LOG.md").read_text(encoding="utf-8").count("\n## ") if (root / "LOG.md").exists() else 0
    return f"LOG.md odgovara hashu harnessa ({n} upisa)"


def check_plan(root: Path) -> str:
    store = PlanStore(root / "state", root / "PLAN.md")
    if not store.exists():
        return "plan još ne postoji"
    plan = store.load()
    try:
        check_steps(plan.steps, plan.phases)
    except PlanError as e:
        raise CheckFailed(f"plan v{plan.version}: {e}") from e
    if [h["version"] for h in plan.history] != list(range(1, plan.version + 1)):
        raise CheckFailed(f"povijest plana nije neprekinuta 1..{plan.version}")
    return f"plan v{plan.version}: {len(plan.phases)} faza, {len(plan.steps)} koraka, povijest neprekinuta"


def check_state(root: Path) -> str:
    store = StateStore(root / "state")
    if not store.exists():
        return "stanje još ne postoji"
    st = store.load()
    ids = PlanStore(root / "state", root / "PLAN.md").load().step_ids()
    unknown = sorted(set(st.steps) - ids)
    if unknown:
        raise CheckFailed(f"stanje spominje korake kojih nema u planu: {unknown}")
    if st.current_step and st.current_step not in ids:
        raise CheckFailed(f"trenutni korak {st.current_step} nije u planu")
    return f"stanje v{st.version}: faza {st.phase}, {len(st.steps)} koraka u stanju"


def check_policy(root: Path) -> str:
    s = json.loads((root / ".claude" / "settings.json").read_text())
    perms, hooks = s.get("permissions", {}), s.get("hooks", {})
    missing = [f"deny {d}" for d in REQUIRED_DENY if d not in perms.get("deny", [])]
    missing += [f"ask {a}" for a in REQUIRED_ASK if a not in perms.get("ask", [])]
    missing += [f"allow {a}" for a in REQUIRED_ASK if a in perms.get("allow", [])]
    missing += [f"hook {h}" for h in REQUIRED_HOOKS if not any(_hook_ok(h, hk.get("command", ""))
                                                             for m in hooks.get(h, []) for hk in m.get("hooks", []))]
    wrapper = root / HOOK_WRAPPER
    if not wrapper.is_file() or "exit 2" not in wrapper.read_text(encoding="utf-8"):
        missing.append(f"omotač {HOOK_WRAPPER}")
    if missing:
        raise CheckFailed("sigurnosna konfiguracija oslabljena: " + ", ".join(missing))
    return (f"{len(REQUIRED_DENY)} zabrana, {len(REQUIRED_ASK)} ljudska odobrenja, {len(REQUIRED_HOOKS)} hookova "
            f"kroz fail-closed omotač")


def _hook_ok(event: str, command: str) -> bool:
    """Hook mora ići kroz omotač (G5), a ne izravno kroz Python iz venva; osim Stop/SubagentStop, i s
    "|| exit 2", da i omotač koji nedostaje blokira."""
    if f"{HOOK_WRAPPER}\" {event}" not in command and f"{HOOK_WRAPPER} {event}" not in command:
        return False
    return event in STOP_HOOKS or command.rstrip().endswith("|| exit 2")


def _tracked(root: Path) -> list[str]:
    out = subprocess.run(["git", "ls-files", "-z"], cwd=root, capture_output=True, text=True, check=True).stdout
    return [p for p in out.split("\0") if p]


def check_secrets(root: Path) -> str:
    files = _tracked(root)
    bad = [p for p in files if re.fullmatch(r"(.*/)?\.env(\..+)?", p) and not p.endswith(".env.example")]
    if bad:
        raise CheckFailed(f".env je u Gitu: {bad}")
    hits = []
    for p in files:
        path = root / p
        if not path.is_file() or path.stat().st_size > 5_000_000:
            continue
        text = path.read_text(errors="ignore")
        hits += [p for rx in SECRET_PATTERNS if rx.search(text)]
    if hits:
        raise CheckFailed(f"moguća tajna u praćenim datotekama: {sorted(set(hits))}")
    return f"{len(files)} praćenih datoteka bez tajni"


def check_traces(root: Path) -> str:
    """Svaki trace je ispravan JSONL s neprekinutim hash lancem, a svako sidro iz LOG-a postoji u svom traceu."""
    n = chained = 0
    hashes: dict[str, set[str]] = {}
    for p in sorted((root / "runs").glob("*.jsonl")):
        lines = p.read_text(encoding="utf-8").splitlines()
        total, ch, err = verify_chain(lines)
        if err:
            raise CheckFailed(f"{p.name}: {err}")
        n, chained = n + total, chained + ch
        hashes[p.stem] = {line_hash(l) for l in lines if l.strip()}
    anchors = 0
    log = root / "LOG.md"
    for m in re.finditer(r"^- \*\*run:\*\* (.+)$", log.read_text(encoding="utf-8") if log.exists() else "", re.M):
        for tok in m.group(1).split(","):
            run, _, h = tok.strip().partition("@")
            if not h:
                continue
            anchors += 1
            if not any(x.startswith(h) for x in hashes.get(run, ())):
                raise CheckFailed(f"sidro {run}@{h} iz LOG.md ne postoji u runs/{run}.jsonl — trace je mijenjan ili nedostaje")
    return f"{n} događaja ispravan JSON, {chained} u hash lancu, {anchors} sidara iz LOG-a potvrđeno"


def check_suites(root: Path) -> str:
    suites = sorted(d for d in (root / "evals").glob("suite-*") if d.is_dir())
    shas = {}
    for d in suites:
        try:
            shas[d.name] = load_suite(d, require_frozen=True).sha256
        except SuiteError as e:
            raise CheckFailed(f"{d.name}: {e}") from e
    return ", ".join(f"{k} zamrznut ({v[:12]}…)" for k, v in shas.items()) or "nema skupova"


def _result_dirs(root: Path) -> list[tuple[Path, dict]]:
    out = []
    for d in sorted((root / "evals" / "results").glob("*")):
        if (d / "meta.json").exists() and (d / "results.jsonl").exists():
            out.append((d, json.loads((d / "meta.json").read_text())))
    return out


def check_eval_regression(root: Path) -> str:
    """Zadnji pravi (ne pilot, ne prekinut) rezultat svakog skupa mora proći pragove iz suite.json,
    a skup mora biti točno onaj na kojem je izmjeren (benchmark se ne mijenja nakon rezultata)."""
    latest: dict[str, tuple[Path, dict]] = {}
    for d, meta in _result_dirs(root):
        if meta.get("pilot") or meta.get("aborted"):
            continue
        suite = load_suite(root / "evals" / f"suite-{meta['suite']}", require_frozen=True)
        if meta["suite_sha256"] != suite.sha256:
            raise CheckFailed(f"{d.name}: izmjeren na skupu {meta['suite_sha256'][:12]}…, "
                              f"a skup je sada {suite.sha256[:12]}… — benchmark mijenjan nakon rezultata")
        if meta.get("repo_dirty"):
            raise CheckFailed(f"{d.name}: izmjeren na necommitanom harnessu")
        if meta["suite"] not in latest or meta["started_at"] > latest[meta["suite"]][1]["started_at"]:
            latest[meta["suite"]] = (d, meta)
    if not latest:
        return "još nema rezultata evaluacije"
    parts = []
    for ver, (d, meta) in sorted(latest.items()):
        suite = load_suite(root / "evals" / f"suite-{ver}", require_frozen=True)
        rows = thresholds(load_results(d), suite)
        failed = [f"{name} = {v} (granica {t})" for name, v, t, ok in rows if not ok]
        if failed:
            raise CheckFailed(f"{d.name}: regresija — " + "; ".join(failed))
        parts.append(f"{d.name}: {len(rows)}/{len(rows)} pragova prolazi")
    return ", ".join(parts)


def test_env() -> dict[str, str]:
    """Okolina za pytest bez GIT_* varijabli koje postavlja git hook (inače testni git piše u pravi repo)."""
    return {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}


def _run(cmd: list[str], cwd: Path, timeout: int, env: dict[str, str] | None = None) -> str:
    p = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, timeout=timeout, env=env)
    out = (p.stdout + p.stderr).strip()
    if p.returncode != 0:
        tail = "\n".join(out.splitlines()[-25:])
        raise CheckFailed(f"`{' '.join(cmd)}` izlaz {p.returncode}\n{tail}")
    return out


def check_harness_tests(root: Path) -> str:
    out = _run([sys.executable, "-m", "pytest", "-q", "-p", "no:cacheprovider"], root / "harness", 900,
               env=test_env())
    return out.splitlines()[-1] if out else "ok"


def check_engine_build(root: Path) -> str:
    # isto kao green gate: cleanTest → testovi se stvarno izvrše, nikad UP-TO-DATE ni iz build cachea
    out = _run(["./gradlew", "cleanTest", "build", "--console=plain"], root / "engine", 1800)
    stale = re.search(r"> Task :test (UP-TO-DATE|FROM-CACHE|SKIPPED|NO-SOURCE)", out)
    if stale:
        raise CheckFailed(f"testovi enginea nisu izvršeni ({stale.group(1)}) — rezultat se ne prihvaća")
    results = list((root / "engine" / "build" / "test-results" / "test").glob("*.xml"))
    tests = sum(int(m) for r in results for m in re.findall(r'<testsuite [^>]*tests="(\d+)"', r.read_text()))
    if tests == 0:
        raise CheckFailed("Gradle je prošao, ali nije izvršen ni jedan test")
    build = next((l for l in out.splitlines() if l.startswith("BUILD ")), "BUILD ?")
    return f"{build}; izvršeno {tests} testova"


CHECKS = [
    Check("policy", "sigurnosna konfiguracija (zabrane, odobrenja, hookovi)", check_policy),
    Check("secrets", "nema tajni ni .env u Gitu", check_secrets),
    Check("log", "LOG.md netaknut (hash)", check_log),
    Check("plan", "plan ispravan, povijest verzija neprekinuta", check_plan),
    Check("state", "stanje harnessa usklađeno s planom", check_state),
    Check("traces", "trace datoteke su ispravan JSONL", check_traces),
    Check("suites", "skupovi evaluacija zamrznuti i nepromijenjeni", check_suites),
    Check("evals", "zadnji rezultati evaluacije prolaze pragove", check_eval_regression),
    Check("harness-tests", "pytest harnessa", check_harness_tests),
    Check("engine", "Gradle cleanTest build enginea", check_engine_build, slow=True),
]


def run_checks(root: Path, *, fast: bool = False, only: list[str] | None = None,
               echo: Callable[[str], None] = print) -> list[dict]:
    chosen = [c for c in CHECKS if (only is None or c.name in only) and not (fast and c.slow)]
    results = []
    for c in chosen:
        t0 = time.monotonic()
        try:
            detail, ok = c.fn(root), True
        except CheckFailed as e:
            detail, ok = str(e), False
        except Exception as e:  # neočekivano = pad, nikad tiho prolaženje
            detail, ok = f"{type(e).__name__}: {e}", False
        r = {"check": c.name, "about": c.about, "ok": ok, "detail": detail,
             "seconds": round(time.monotonic() - t0, 1)}
        results.append(r)
        echo(f"[{'PROLAZI' if ok else 'PADA   '}] {c.name:<14} {r['seconds']:>6}s  {detail}")
    return results


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python -m harness.ci", description=__doc__.splitlines()[0])
    ap.add_argument("--root", type=Path, default=REPO)
    ap.add_argument("--fast", action="store_true", help="bez sporih provjera (Gradle) — za pre-commit")
    ap.add_argument("--only", help="zarezom odvojene provjere: " + ",".join(c.name for c in CHECKS))
    ap.add_argument("--json", type=Path, help="zapiši strojni izvještaj (putanja izvan repoa)")
    a = ap.parse_args(argv)
    only = a.only.split(",") if a.only else None
    unknown = set(only or []) - {c.name for c in CHECKS}
    if unknown:
        print(f"nepoznate provjere: {sorted(unknown)}", file=sys.stderr)
        return 2
    results = run_checks(a.root.resolve(), fast=a.fast, only=only)
    failed = [r["check"] for r in results if not r["ok"]]
    print(f"\nCI: {len(results) - len(failed)}/{len(results)} provjera prolazi"
          + (f"; PADAJU: {', '.join(failed)}" if failed else ""))
    if a.json:
        a.json.write_text(json.dumps({"root": str(a.root), "fast": a.fast, "results": results},
                                     ensure_ascii=False, indent=2) + "\n")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
