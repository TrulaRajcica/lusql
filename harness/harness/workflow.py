"""Tijek koraka za Claude Code harness — deterministička pravila koja ne smiju ovisiti o modelu.

Orkestrator (glavna Claude Code sesija) ove funkcije zove kao MCP alate (mcp_server.py):

  step_start   → provjera faze, ovisnosti i fix budžeta; broji pokušaj; bira model (eskalacija)
  step_finish  → SAM pokreće green gate (acceptance + svi niži testovi); zeleno = gotovo + LOG PASS,
                 crveno = LOG FAIL i povratna informacija, ili BLOCKED kad je budžet potrošen
                 (pokušaji, minute ili max_cost_usd — zbroj troška svih pokušaja koraka)
  step_block   → sub-agent je prijavio nejasno sučelje / izvan opsega → BLOCKED (stop & report)
  step_retry   → odblokiranje (u settings.json traži potvrdu čovjeka)
  plan_save    → validacija i spremanje plana + PLAN.md (traži potvrdu čovjeka)
  phase_complete → phase gate (cijeli build) i otključavanje sljedeće faze (traži potvrdu čovjeka)
  log_note     → odluka, odstupanje ili napomena u LOG.md

LOG.md i state/ mijenjaju se SAMO ovdje (hook odbija izravno uređivanje).
Trošak pokušaja se zbraja iz tracea: hook SubagentStop zapisuje tokene i cijenu sub-agenta uz korak.
"""

from __future__ import annotations

import json
import os
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from . import models
from . import trace
from .gate import Gate, GateResult, count_tests, ignored_test_files
from .logbook import LogEntry, Logbook
from .plan import PHASE_SCHEMA, STEP_SCHEMA, Plan, PlanError, PlanStore, check_steps, render_markdown, to_step
from .prompts import render_step
from .state import HarnessState, StateStore, StepState
from .tools import ToolInputError, validate

LAST_PHASE = 8
BY = "claude-code"


class WorkflowError(RuntimeError):
    pass


def _now() -> datetime:
    return datetime.now(timezone.utc)


FAULT_ENV = "LUSQL_FAULT_RED_ATTEMPTS"


def fault_red_attempts() -> int:
    """Ubacivanje greške za evaluacije: prvih N pokušaja svakog koraka gate je namjerno crven.

    Postavlja ga samo eval sandbox (u svom .mcp.json), nikad pravi projekt. Svaki takav ishod
    je u LOG-u izričito označen kao INJECTED FAULT, pa se ne može zamijeniti za pravi rezultat.
    """
    try:
        return max(0, int(os.environ.get(FAULT_ENV, "0")))
    except ValueError:
        return 0


class Workflow:
    def __init__(self, root: Path, gate: Gate | None = None, clock=_now) -> None:
        self.root = Path(root)
        self.store = StateStore(self.root / "state")
        self.plans = PlanStore(self.root / "state", self.root / "PLAN.md")
        self.logbook = Logbook(self.root / "LOG.md", self.root / "state" / "log.sha256")
        self.gate = gate or Gate(self.root / "engine")
        self.clock = clock

    # --- pomoćno -------------------------------------------------------

    def _plan(self) -> Plan:
        self.logbook.verify()        # prije ikakve promjene stanja: LOG mora biti netaknut
        if not self.plans.exists():
            raise WorkflowError("plan još ne postoji — prvo plan_save (uz odobrenje)")
        return self.plans.load()

    def _step(self, plan: Plan, step_id: str) -> dict:
        for s in plan.steps:
            if s["id"] == step_id:
                return s
        raise WorkflowError(f"nema koraka {step_id} u planu")

    def _save(self, state: HarnessState, reason: str) -> HarnessState:
        state = self.store.save(state, expected_version=state.version, by=BY, reason=reason)
        if self.plans.exists():
            self.plans.plan_md.write_text(render_markdown(self.plans.load(), state), encoding="utf-8")
        return state

    def _log(self, **kw) -> None:
        self.logbook.append(LogEntry(**kw), now=self.clock())

    def _subagent_events(self):
        for f in sorted((self.root / "runs").glob("*.jsonl")):
            for line in f.read_text(encoding="utf-8").splitlines():
                try:
                    e = json.loads(line)
                except ValueError:
                    continue
                if e.get("kind") == "subagent.stop":
                    yield e

    def _usage(self, step_id: str, attempt: int) -> tuple[float, str, list[str]]:
        """Zbroj troška sub-agenata za pokušaj, iz svih traceova (korak može trajati kroz više sesija)."""
        cost, t, runs = 0.0, {"in": 0, "cache_r": 0, "cache_w": 0, "out": 0}, []
        for e in self._subagent_events():
            if e.get("step_id") == step_id and e.get("attempt") == attempt:
                cost += float(e.get("cost_usd") or 0)
                t["in"] += int(e.get("input_tokens") or 0)
                t["cache_r"] += int(e.get("cache_read_tokens") or 0)
                t["cache_w"] += int(e.get("cache_write_tokens") or 0)
                t["out"] += int(e.get("output_tokens") or 0)
                if e.get("run_id") and e.get("run_id") not in runs:
                    runs.append(e.get("run_id"))
        tokens = f"tokeni ulaz {t['in']} + cache čitanje {t['cache_r']} + cache upis {t['cache_w']}, izlaz {t['out']}"
        return cost, tokens, runs

    def _overhead(self, state: HarnessState) -> tuple[float, str]:
        """Sub-agenti izvan koraka (planer, recenzent) od zadnjeg obračuna: uračunaj u ukupni trošak."""
        since = state.overhead_counted_until or ""
        per: dict[str, float] = {}
        latest = since
        for e in self._subagent_events():
            if e.get("step_id") is None and e.get("agent_type") and str(e.get("ts", "")) > since:
                per[e["agent_type"]] = per.get(e["agent_type"], 0.0) + float(e.get("cost_usd") or 0)
                latest = max(latest, str(e.get("ts", "")))
        state.overhead_counted_until = latest or None
        total = sum(per.values())
        state.total_cost_usd += total
        return total, ", ".join(f"{k} ${v:.4f}" for k, v in sorted(per.items())) or "—"

    def _step_costs(self, steps) -> list[float]:
        ids = {s.id for s in steps}
        return [float(e.get("cost_usd") or 0) for e in self._subagent_events() if e.get("step_id") in ids]

    def _minutes(self, st: StepState) -> float:
        if not st.started_at:
            return 0.0
        return (self.clock() - datetime.fromisoformat(st.started_at)).total_seconds() / 60

    def _anchors(self, runs: list[str]) -> str:
        """Run id-ovi sa sidrom: hash zadnjeg retka tracea u trenutku upisa (LOG ga čuva svojim hashom)."""
        out = []
        for r in runs:
            h = trace.head(self.root / "runs" / f"{r}.jsonl")
            out.append(f"{r}@{h[:16]}" if h else r)
        return ", ".join(out)

    def _test_guard(self, state: HarnessState) -> tuple[bool, str, tuple[int, int]]:
        """Broj izvršenih testova ne smije pasti, a broj preskočenih ne smije rasti u odnosu na zadnji zeleni gate.

        Hvata isključivanje testova kroz build skriptu, @Disabled ili brisanje — gate bi inače bio zelen."""
        executed, skipped = count_tests(self.root / "engine") or (0, 0)
        problems = []
        if executed < state.tests_executed:
            problems.append(f"broj izvršenih testova pao je s {state.tests_executed} na {executed}")
        if skipped > state.tests_skipped:
            problems.append(f"broj preskočenih testova porastao je s {state.tests_skipped} na {skipped}")
        ignored = ignored_test_files(self.root)
        if ignored:
            return False, ("ČUVAR TESTOVA: testovi u datotekama koje Git ignorira (" + ", ".join(ignored[:5]) +
                           "). Gate bi ih brojao, a commit i CI ne bi. Premjesti ih u paket koji se ne ignorira "
                           "ili to prijavi čovjeku; .gitignore ne mijenjaj na svoju ruku."), (executed, skipped)
        if problems:
            return False, ("ČUVAR TESTOVA: " + "; ".join(problems) + ". Testovi se ne smiju isključivati, "
                           "preskakati ni brisati da bi gate prošao (CLAUDE.md, pravilo 4). Ako je smanjenje "
                           "namjerno, odobrava ga čovjek u svom terminalu: python -m harness.recover "
                           "--accept-tests \"razlog\"."), (executed, skipped)
        return True, "", (executed, skipped)

    @staticmethod
    def _over_budget(step: dict, st: StepState) -> str | None:
        """G4: zbroj troška svih pokušaja koraka prema max_cost_usd (bez polja = bez granice)."""
        limit = step.get("max_cost_usd")
        if limit is None or st.cost_usd < limit:
            return None
        return (f"budžet koraka prekoračen: ${st.cost_usd:.4f} od dopuštenih ${limit:g} (max_cost_usd) "
                f"nakon {st.attempts}/{step['max_attempts']} pokušaja")

    def _block(self, state: HarnessState, step: dict, st: StepState, reason: str, *, agent: str = "",
               files: list[str] | None = None, cost: float = 0.0, runs: list[str] | None = None) -> dict:
        st.status, st.last_error = "blocked", reason[:1000]
        state.current_step = None
        state.total_cost_usd += cost
        self._save(state, f"{step['id']} blokiran")
        self._log(step_id=step["id"], title=step["title"], agent=agent or step["agent"], model=st.model or "—",
                  outcome="BLOCKED — STOP & REPORT", attempts=st.attempts, files=files or [], cost_usd=cost,
                  notes=reason[:1500], run_id=self._anchors(runs or []))
        return {"ok": True, "status": "blocked", "stop": True,
                "message": f"STOP & REPORT: {step['id']} je blokiran. Javi čovjeku razlog i stani. Razlog: {reason[:600]}"}

    # --- koraci --------------------------------------------------------

    def step_start(self, step_id: str) -> dict[str, Any]:
        plan, state = self._plan(), self.store.load()
        step = self._step(plan, step_id)
        if state.phase_status != "executing":
            raise WorkflowError(f"faza {state.phase} nije u izvršavanju (stanje: {state.phase_status})")
        if step["phase"] != state.phase:
            raise WorkflowError(f"{step_id} je u fazi {step['phase']}, aktivna je faza {state.phase} — faza po fazu")
        missing = [d for d in step["depends_on"] if state.steps.get(d, StepState(d)).status != "done"]
        if missing:
            raise WorkflowError(f"{step_id} ovisi o koracima koji nisu gotovi: {', '.join(missing)}")
        cur = state.current_step
        if cur and cur != step_id and state.steps.get(cur, StepState(cur)).status == "in_progress":
            raise WorkflowError(f"korak {cur} je još u tijeku — završi ga ili blokiraj prije novog")
        st = state.steps.get(step_id) or StepState(step_id)
        if st.status == "done":
            raise WorkflowError(f"{step_id} je već gotov")
        if st.status == "blocked":
            raise WorkflowError(f"{step_id} je blokiran — treba step_retry uz ljudsko odobrenje")
        if st.attempts >= step["max_attempts"]:
            return self._block(state, step, st, f"fix budžet potrošen ({st.attempts}/{step['max_attempts']} pokušaja)")
        if self._minutes(st) > step["max_minutes"]:
            return self._block(state, step, st, f"vremenski budžet potrošen ({self._minutes(st):.0f}/{step['max_minutes']} min)")
        over = self._over_budget(step, st)
        if over:
            return self._block(state, step, st, over)

        resumed = st.status == "in_progress"
        st.attempts += 1
        st.status = "in_progress"
        st.model = models.model_for_attempt(step["model"], st.attempts)
        st.started_at = st.started_at or self.clock().isoformat(timespec="seconds")
        state.steps[step_id] = st
        state.current_step = step_id
        self._save(state, f"{step_id} pokušaj {st.attempts}")
        return {
            "ok": True, "status": "in_progress", "attempt": st.attempts, "max_attempts": step["max_attempts"],
            "max_minutes": step["max_minutes"], "agent": step["agent"], "model": st.model,
            "escalated": st.model != step["model"], "resumed_after_failure": resumed,
            "last_error": st.last_error,
            "brief": render_step(to_step(step)),
            "next": f"Delegiraj korak sub-agentu '{step['agent']}' (model {st.model}) s briefom i, ako postoji, "
                    f"last_error kao povratnom informacijom. Zatim pozovi step_finish.",
        }

    def _gates(self, step: dict) -> tuple[bool, list[GateResult], str]:
        args = ["--tests", step["test_filter"]] if step["test_filter"] else []
        results = [self.gate.run(step["gate_command"], args)]
        if results[0].passed and args:                      # regresija: svi niži testovi
            results.append(self.gate.run("test", []))
        passed = all(r.passed for r in results)
        cmd = " && ".join(" ".join(["./gradlew", r.name, *(args if i == 0 else [])]) for i, r in enumerate(results))
        return passed, results, cmd

    def step_finish(self, step_id: str, summary: str, files: list[str]) -> dict[str, Any]:
        plan, state = self._plan(), self.store.load()
        step = self._step(plan, step_id)
        st = state.steps.get(step_id)
        if st is None or st.status != "in_progress":
            raise WorkflowError(f"{step_id} nije u tijeku — prvo step_start")
        missing = [f for f in step["files"] if not (self.root / f).exists()]
        fault = fault_red_attempts()
        if st.attempts <= fault:                            # eval: namjerno crven gate (vidi fault_red_attempts)
            passed, results, cmd = False, [GateResult("fault", False, 1, 0.0,
                                                      f"INJECTED FAULT (eval): gate je namjerno crven za pokušaj "
                                                      f"{st.attempts}/{fault}; kod nije provjeren.")], "injected fault"
        elif missing:                                       # cilj koraka: sve njegove datoteke moraju postojati
            passed, results, cmd = False, [GateResult("files", False, 1, 0.0,
                                                      "nedostaju datoteke koraka: " + ", ".join(missing))], "provjera datoteka"
        else:
            passed, results, cmd = self._gates(step)
            if passed and step["gate_command"] in ("build", "test"):
                ok, why, counts = self._test_guard(state)
                if not ok:
                    passed = False
                    results.append(GateResult("čuvar testova", False, 1, 0.0, why))
                else:
                    state.tests_executed, state.tests_skipped = counts
        cost, tokens, runs = self._usage(step_id, st.attempts)
        st.cost_usd += cost
        over = self._over_budget(step, st)
        result_txt = " / ".join(f"{r.name}: {'zeleno' if r.passed else 'CRVENO'} ({r.duration_s:.1f}s)" for r in results)

        if passed:
            st.status, st.last_error = "done", None
            state.current_step = None
            state.total_cost_usd += cost
            self._save(state, f"{step_id} gotov")
            # Zeleni korak ostaje gotov i kad je budžet prekoračen: novac je već potrošen, a rad je
            # provjeren. Prekoračenje se samo jasno bilježi u LOG.
            note = f" UPOZORENJE: {over}." if over else ""
            self._log(step_id=step_id, title=step["title"], agent=step["agent"], model=st.model or "—",
                      outcome="PASS", test_command=cmd, test_result=result_txt, attempts=st.attempts,
                      files=files, cost_usd=cost, notes=f"{summary[:800]} ({tokens}){note}",
                      run_id=self._anchors(runs))
            out = {"ok": True, "status": "done", "passed": True, "gate": result_txt, "cost_usd": round(cost, 6),
                   "step_cost_usd": round(st.cost_usd, 6)}
            return {**out, "budget_exceeded": over} if over else out

        tail = results[-1].output_tail[-3000:]
        infra = next((r for r in results if not r.retriable), None)
        if infra is not None:                               # fatalno: pala je okolina, ne kod koraka
            out = self._block(state, step, st, "infrastrukturna greška gatea (nije greška koda; novi pokušaj ni jači "
                              f"model ne pomažu, okolinu mora popraviti čovjek): {infra.output_tail[-800:]}",
                              files=files, cost=cost, runs=runs)
            return {**out, "passed": False, "gate": result_txt, "failure_kind": "infra", "retriable": False}

        if over:                                            # G4: crven gate preko budžeta → nema novog pokušaja
            out = self._block(state, step, st, f"{over}; gate crven, zadnji izlaz: {tail[-800:]}",
                              files=files, cost=cost, runs=runs)
            return {**out, "passed": False, "gate": result_txt, "budget_exceeded": over}

        if st.attempts >= step["max_attempts"] or self._minutes(st) > step["max_minutes"]:
            out = self._block(state, step, st, f"gate crven nakon {st.attempts}/{step['max_attempts']} pokušaja; "
                              f"zadnji izlaz: {tail[-800:]}", files=files, cost=cost, runs=runs)
            return {**out, "passed": False, "gate": result_txt}
        st.last_error = "GATE JE CRVEN. Izlaz:\n" + tail
        state.total_cost_usd += cost
        self._save(state, f"{step_id} pokušaj {st.attempts} crven")
        self._log(step_id=step_id, title=step["title"], agent=step["agent"], model=st.model or "—",
                  outcome=f"FAIL (pokušaj {st.attempts}/{step['max_attempts']})", test_command=cmd,
                  test_result=result_txt, attempts=st.attempts, files=files, cost_usd=cost,
                  notes=f"{summary[:400]} — gate crven, slijedi popravak", run_id=self._anchors(runs))
        return {"ok": True, "status": "in_progress", "passed": False, "gate": result_txt, "output_tail": tail,
                "failure_kind": results[-1].failure_kind or "test", "retriable": True,
                "attempts_left": step["max_attempts"] - st.attempts,
                "next": "Pozovi step_start za sljedeći pokušaj i proslijedi izlaz gatea sub-agentu. Testove ne slabi."}

    def step_block(self, step_id: str, reason: str, missing: str) -> dict[str, Any]:
        plan, state = self._plan(), self.store.load()
        step = self._step(plan, step_id)
        st = state.steps.get(step_id)
        if st is None or st.status != "in_progress":
            raise WorkflowError(f"{step_id} nije u tijeku")
        cost, _, runs = self._usage(step_id, st.attempts)
        st.cost_usd += cost
        return self._block(state, step, st, f"sub-agent je prijavio blokadu: {reason}. Nedostaje: {missing}",
                           cost=cost, runs=runs)

    def step_retry(self, step_id: str, reason: str) -> dict[str, Any]:
        plan, state = self._plan(), self.store.load()
        step = self._step(plan, step_id)
        st = state.steps.get(step_id)
        if st is None or st.status != "blocked":
            raise WorkflowError(f"{step_id} nije blokiran")
        old = st.last_error
        state.steps[step_id] = StepState(step_id)
        self._save(state, f"{step_id} odblokiran uz odobrenje")
        self._log(step_id=step_id, title=step["title"], agent="orkestrator", model="—", outcome="INFO",
                  notes=f"Odblokirano uz ljudsko odobrenje. Razlog: {reason[:600]}. Prethodna blokada: {(old or '')[:400]}")
        return {"ok": True, "status": "pending"}

    # --- plan i faze ---------------------------------------------------

    def plan_validate(self, phases: list[dict] | None, steps: list[dict]) -> tuple[list[dict], list[dict]]:
        self.logbook.verify()
        old = self.plans.load() if self.plans.exists() else None
        if phases is None and old is None:
            raise WorkflowError("prvi plan mora sadržavati faze")
        try:
            for p in phases or []:
                validate(PHASE_SCHEMA, p, "faza")
            for s in steps:
                validate(STEP_SCHEMA, s, "korak")
        except ToolInputError as e:
            raise WorkflowError(str(e)) from e
        phases = phases if phases is not None else old.phases
        state = self.store.load()
        merged = {s["id"]: s for s in (old.steps if old else [])}
        for s in steps:
            prev = merged.get(s["id"])
            if prev and state.steps.get(s["id"], StepState(s["id"])).status == "done" and prev != s:
                raise WorkflowError(f"{s['id']} je gotov — gotovi koraci se ne mijenjaju")
            merged[s["id"]] = s
        ordered = sorted(merged.values(), key=lambda s: (s["phase"], s["id"]))   # S-1001 (faza 10) iza S-901
        try:
            check_steps(ordered, phases)
        except PlanError as e:
            raise WorkflowError(str(e)) from e
        return phases, ordered

    def plan_save(self, phases: list[dict] | None, steps: list[dict], change: str, model: str) -> dict[str, Any]:
        phases, ordered = self.plan_validate(phases, steps)
        old = self.plans.load() if self.plans.exists() else Plan(0, [], [], [])
        plan = self.plans.save(Plan(old.version, phases, ordered, old.history), approved_by="čovjek (potvrda u Claude Codeu)",
                               change=change, run_id=BY, model=model)
        state = self.store.load()
        reopened = ""
        if state.phase_status == "planning" and plan.steps_for(state.phase):
            state.phase_status = "executing"
        elif state.phase_status == "complete":
            nxt = self._maintenance_phase(plan, state)
            if nxt is not None:
                state.phase, state.phase_status = nxt, "executing"
                reopened = f" Održavanje nakon završene gradnje: otvorena faza {nxt}."
        extra, breakdown = self._overhead(state)
        state = self._save(state, f"plan v{plan.version}: {change}")
        n_phase = len(plan.steps_for(state.phase))
        self._log(step_id="PLAN", title=f"Plan v{plan.version} odobren", agent="planer", model=model,
                  outcome="INFO", cost_usd=extra,
                  notes=f"{change}.{reopened} Koraka u aktivnoj fazi {state.phase}: {n_phase}. "
                        f"Sub-agenti izvan koraka: {breakdown}.")
        return {"ok": True, "version": plan.version, "phase": state.phase, "phase_status": state.phase_status,
                "steps_in_phase": n_phase}

    @staticmethod
    def _maintenance_phase(plan: Plan, state: HarnessState) -> int | None:
        """Kad je gradnja gotova (faze 0..LAST_PHASE zatvorene), plan smije dodati fazu održavanja s brojem većim
        od LAST_PHASE (npr. 9 "Održavanje"). Faze iz specifikacije se nikad ponovno ne otvaraju. Vraća najnižu
        takvu fazu koja ima nedovršen korak, ili None."""
        for p in sorted(plan.phases, key=lambda p: p["number"]):
            n = p["number"]
            if n > LAST_PHASE and n >= state.phase and any(
                    state.steps.get(s.id, StepState(s.id)).status != "done" for s in plan.steps_for(n)):
                return n
        return None

    def phase_complete(self) -> dict[str, Any]:
        plan, state = self._plan(), self.store.load()
        n = state.phase
        if state.phase_status != "executing":
            raise WorkflowError(f"faza {n} nije u izvršavanju")
        open_steps = [s.id for s in plan.steps_for(n) if state.steps.get(s.id, StepState(s.id)).status != "done"]
        if open_steps:
            raise WorkflowError(f"faza {n} ima nedovršene korake: {', '.join(open_steps)}")
        r = self.gate.run("build")
        if r.passed:
            ok, why, counts = self._test_guard(state)
            if ok:
                state.tests_executed, state.tests_skipped = counts
            else:
                r = GateResult("build", False, 1, r.duration_s, why)
        if not r.passed:
            self._log(step_id=f"FAZA {n}", title="Phase gate CRVEN", agent="orkestrator", model="—", outcome="INFO",
                      test_command="./gradlew build", test_result="CRVENO", notes=r.output_tail[-800:])
            return {"ok": True, "passed": False, "output_tail": r.output_tail[-3000:]}
        nxt = n + 1 if n < LAST_PHASE else n                # faza održavanja (> LAST_PHASE) se zatvara u "complete"
        state.phase, state.phase_status = nxt, ("planning" if n < LAST_PHASE else "complete")
        state.current_step = None
        extra, breakdown = self._overhead(state)
        phase_cost = sum(self._step_costs(plan.steps_for(n)))
        self._save(state, f"faza {n} zatvorena")
        self._log(step_id=f"FAZA {n}", title="Faza zelena i zatvorena", agent="orkestrator", model="—",
                  outcome="INFO", test_command="./gradlew build", test_result=f"zeleno ({r.duration_s:.1f}s)",
                  cost_usd=extra,
                  notes=f"zatvoreno uz ljudsko odobrenje; sljedeća faza: {nxt if n < LAST_PHASE else '—'}. "
                        f"Trošak koraka faze ${phase_cost:.4f}; sub-agenti izvan koraka: {breakdown}; "
                        f"ukupno projekt ${state.total_cost_usd:.4f}.")
        return {"ok": True, "passed": True, "next_phase": nxt, "phase_status": state.phase_status}

    def log_note(self, title: str, notes: str, kind: str = "INFO") -> dict[str, Any]:
        self._log(step_id=kind, title=title[:200], agent="orkestrator", model="—", outcome="INFO", notes=notes[:3000])
        return {"ok": True}
