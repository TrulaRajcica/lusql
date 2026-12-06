"""Vanjska petlja: faza po fazu. Planiraj fazu → (uz odobrenje) spremi plan → izvrši korake kroz
kontroler → phase gate (cijeli build) → (uz odobrenje) zatvori fazu i otključaj sljedeću.

Sve trajno stanje je na disku (state/, PLAN.md, LOG.md, runs/), pa svaki novi proces nastavlja točno
gdje je prethodni stao. Korak koji je ostao 'in_progress' (prekid usred rada) bilježi se i ponavlja.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path

from .agent import LlmStepAgent
from .controller import Controller
from .errors import FatalError
from .gate import Gate
from .llm import LlmBackend
from .logbook import LogEntry, Logbook
from .plan import Plan, PlanStore, render_markdown
from .planner import Planner, spec_text
from .policy import Action, Approver, PolicyDenied, PolicyGate
from .state import StateStore, StepState
from .tools import Toolbox
from .trace import Tracer

LAST_PHASE = 8


@dataclass
class RunReport:
    phase: int
    done: list[str] = field(default_factory=list)
    blocked: str | None = None
    reason: str = ""
    phase_completed: bool = False
    cost_usd: float = 0.0


class Orchestrator:
    def __init__(self, root: Path, backend: LlmBackend, approver: Approver, *, tracer: Tracer | None = None,
                 gate: Gate | None = None, planner: Planner | None = None, max_cost_usd: float = 5.0,
                 agent_factory=None) -> None:
        self.root = Path(root)
        self.tracer = tracer or Tracer(self.root / "runs")
        self.store = StateStore(self.root / "state")
        self.plans = PlanStore(self.root / "state", self.root / "PLAN.md")
        self.logbook = Logbook(self.root / "LOG.md", self.root / "state" / "log.sha256")
        self.engine = self.root / "engine"
        self.gate = gate or Gate(self.engine)
        self.backend = backend
        self.planner = planner or Planner(backend)
        self.approver = approver
        self.policy = PolicyGate(approver, tracer=self.tracer,
                                 existing=lambda rel: (self.root / rel).exists())
        self.max_cost_usd = max_cost_usd
        self.agent_factory = agent_factory      # npr. ClaudeCodeStepAgent; zadano LlmStepAgent nad backendom

    # --- pomoćno -------------------------------------------------------

    def _rules(self) -> str:
        p = self.root / "CLAUDE.md"
        return p.read_text(encoding="utf-8") if p.exists() else ""

    def _spec(self) -> str:
        return spec_text(self.root / "docs" / "spec" / "lusql.html")

    def _engine_tree(self) -> str:
        if not self.engine.exists():
            return ""
        skip = {".gradle", "build", ".git"}
        files = [str(p.relative_to(self.root)) for p in sorted(self.engine.rglob("*"))
                 if p.is_file() and not skip.intersection(p.relative_to(self.engine).parts)]
        return "\n".join(files[:400])

    def _log_tail(self, chars: int = 6000) -> str:
        p = self.root / "LOG.md"
        return p.read_text(encoding="utf-8")[-chars:] if p.exists() else ""

    def render_plan(self) -> None:
        if self.plans.exists():
            self.plans.plan_md.write_text(render_markdown(self.plans.load(), self.store.load()), encoding="utf-8")

    def _info(self, step_id: str, title: str, notes: str, model: str = "—", cost: float = 0.0) -> None:
        self.logbook.append(LogEntry(step_id=step_id, title=title, agent="orchestrator", model=model,
                                     outcome="INFO", cost_usd=cost, notes=notes, run_id=self.tracer.run_id))

    def _update_state(self, reason: str, **changes) -> None:
        s = self.store.load()
        for k, v in changes.items():
            setattr(s, k, v)
        self.store.save(s, expected_version=s.version, by="orchestrator", reason=reason)

    def _approve(self, kind: str, detail: str) -> None:
        self.policy.authorize(Action(kind, detail=detail))      # PolicyDenied ako čovjek ne odobri

    # --- planiranje ----------------------------------------------------

    def bootstrap(self) -> Plan:
        if self.plans.exists():
            raise FatalError("plan već postoji — bootstrap se radi samo jednom (za iduće faze: plan-phase)")
        if not self.store.exists():
            self.store.save(self.store.load(), expected_version=0, by="orchestrator", reason="inicijalizacija")
        with self.tracer.span("bootstrap", model=self.planner.model) as sp:
            data = self.planner.bootstrap(self._spec(), self._rules())
            sp.update(cost_usd=round(self.planner.cost_usd, 6), steps=len(data["steps"]))
        preview = Plan(0, data["phases"], data["steps"], [])
        self._approve("change_plan", "BOOTSTRAP: faze 0–8 + koraci Faze 0\n" + _summary(preview, 0))
        plan = self.plans.save(preview, approved_by="human", change="bootstrap: faze 0–8, koraci Faze 0",
                               run_id=self.tracer.run_id, model=self.planner.last_model)
        self._update_state("plan odobren", phase=0, phase_status="executing")
        self.render_plan()
        self._info("PLAN", "Bootstrap plana odobren",
                   f"{len(data['steps'])} koraka u Fazi 0. Napomene planera: {data['notes']}",
                   self.planner.last_model, self.planner.cost_usd)
        return plan

    def plan_phase(self) -> Plan:
        plan = self.plans.load()
        state = self.store.load()
        n = state.phase
        if state.phase_status != "planning":
            raise FatalError(f"faza {n} je u stanju '{state.phase_status}', ne 'planning'")
        if plan.steps_for(n):
            raise FatalError(f"faza {n} već ima korake")
        with self.tracer.span("plan_phase", phase=n, model=self.planner.model) as sp:
            data = self.planner.plan_phase(n, plan, self._spec(), self._rules(), self._engine_tree(), self._log_tail())
            sp.update(cost_usd=round(self.planner.cost_usd, 6), steps=len(data["steps"]))
        candidate = Plan(plan.version, plan.phases, plan.steps + data["steps"], plan.history)
        self._approve("change_plan", f"Razrada Faze {n}\n" + _summary(candidate, n))
        plan = self.plans.save(candidate, approved_by="human", change=f"razrada Faze {n} ({len(data['steps'])} koraka)",
                               run_id=self.tracer.run_id, model=self.planner.last_model)
        self._update_state(f"plan faze {n} odobren", phase_status="executing")
        self.render_plan()
        self._info("PLAN", f"Plan Faze {n} odobren", f"{len(data['steps'])} koraka. Napomene planera: {data['notes']}",
                   self.planner.last_model, self.planner.cost_usd)
        return plan

    # --- izvršavanje ---------------------------------------------------

    def make_agent(self):
        if self.agent_factory is not None:
            return self.agent_factory()
        # Agent se sam provjerava izravnim gateom (uključuje jednokratni 'wrapper'); mjerodavni green
        # gate kontrolera ide kroz self.gate (zadano preko MCP servera).
        agent_gate = Gate(self.engine)

        def toolbox():
            return Toolbox(self.root, self.policy, agent_gate, tracer=self.tracer)
        return LlmStepAgent(self.backend, toolbox, tracer=self.tracer)

    def run(self, agent=None) -> RunReport:
        """Izvrši sve preostale korake aktivne faze; na kraju phase gate. Staje na prvom blokiranom koraku."""
        state = self.store.load()
        n = state.phase
        report = RunReport(phase=n)
        if state.phase_status != "executing":
            raise FatalError(f"faza {n} nije spremna za izvršavanje (stanje: {state.phase_status})")
        plan = self.plans.load()
        agent = agent or self.make_agent()
        controller = Controller(store=self.store, logbook=self.logbook, tracer=self.tracer, gate=self.gate,
                                max_cost_usd=self.max_cost_usd)

        with self.tracer.span("phase", phase=n) as sp:
            for step in plan.steps_for(n):
                st = self.store.load().steps.get(step.id, StepState(id=step.id))
                if st.status == "done":
                    continue
                if st.status == "blocked":
                    report.blocked, report.reason = step.id, f"korak je blokiran: {st.last_error} (vidi `retry`)"
                    break
                if st.status == "in_progress":
                    self._info(step.id, "Nastavak nakon prekida",
                               f"korak je ostao 'in_progress' (pokušaj {st.attempts}); ponavlja se s novim budžetom")
                result = controller.run_step(step, agent)
                report.cost_usd += result.cost_usd
                self.render_plan()
                if result.status != "done":
                    report.blocked, report.reason = step.id, result.reason
                    break
                report.done.append(step.id)
            else:
                report.phase_completed = self._phase_gate(n)
                if not report.phase_completed:
                    report.reason = "phase gate nije prošao ili zatvaranje faze nije odobreno"
            sp.update(ok=report.blocked is None, done=report.done, blocked=report.blocked,
                      cost_usd=round(report.cost_usd, 6))
        self.render_plan()
        return report

    def _phase_gate(self, n: int) -> bool:
        with self.tracer.span("phase_gate", phase=n) as g:
            result = self.gate.run("build")
            g.update(ok=result.passed, returncode=result.returncode)
        if not result.passed:
            self._info(f"FAZA {n}", "Phase gate CRVEN", "cijeli build ne prolazi: " + result.output_tail[-600:])
            return False
        try:
            self._approve("complete_phase", f"Faza {n}: svi koraci zeleni i cijeli build prolazi. Zatvoriti fazu?")
        except PolicyDenied:
            self._info(f"FAZA {n}", "Zatvaranje faze nije odobreno", "faza ostaje otvorena")
            return False
        nxt = min(n + 1, LAST_PHASE)
        status = "planning" if n < LAST_PHASE else "complete"
        self._update_state(f"faza {n} zatvorena", phase=nxt, phase_status=status, current_step=None)
        self._info(f"FAZA {n}", "Faza zelena i zatvorena", f"build prolazi; sljedeća faza: {nxt if n < LAST_PHASE else '—'}")
        return True

    def retry(self, step_id: str) -> None:
        st = self.store.load().steps.get(step_id)
        if st is None or st.status != "blocked":
            raise FatalError(f"{step_id} nije blokiran")
        self._approve("change_plan", f"Ponovno pokretanje blokiranog koraka {step_id} (razlog blokade: {st.last_error})")
        s = self.store.load()
        s.steps[step_id] = StepState(id=step_id)
        self.store.save(s, expected_version=s.version, by="human", reason=f"retry {step_id}")
        self._info(step_id, "Odblokirano za ponovni pokušaj", f"prethodna blokada: {st.last_error}")
        self.render_plan()


def _summary(plan: Plan, phase: int) -> str:
    lines = []
    for s in plan.steps:
        if s["phase"] == phase:
            lines.append(f"  {s['id']} {s['title']}  [{s['agent']} · {s['model']}]  files={len(s['files'])}")
    return "\n".join(lines)
