"""Kontroler unutarnje petlje: jedan korak → pokušaji → gate → zapis → napredak ili stani-i-prijavi.

Petlja po koraku:
  1. budžet dopušta novi pokušaj? (pokušaji / vrijeme / cijena)
  2. odaberi model (zadani; nakon N neuspjeha eskaliraj na jači)
  3. sub-agent izvrši korak (sa feedbackom prethodnog neuspjeha)
  4. green gate (compile + acceptance + niži testovi)
  5. zeleno → LOG + state 'done'; crveno → feedback i natrag na 1
  6. budžet potrošen ili fatalna greška → LOG stop-report + state 'blocked', NIKAD 'done'
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Protocol

from . import models
from .budget import Budget, BudgetExceeded
from .errors import FatalError, RetriableError
from .gate import Gate, GateResult
from .logbook import LogEntry, Logbook
from .policy import PolicyDenied
from .state import StateStore, StepState
from .trace import Tracer


@dataclass(frozen=True)
class Step:
    """Ugovor koraka — polja iz spec §06 (Anatomy of one contained step)."""
    id: str
    title: str
    goal: str
    agent: str
    model: str
    files: list[str]
    interface: str
    depends_on: list[str]
    acceptance: str
    gate_command: str = "test"
    gate_args: list[str] = field(default_factory=list)
    out_of_scope: str = ""
    max_attempts: int = 3
    max_minutes: float = 15
    max_cost_usd: float | None = None   # gornja granica troška koraka (None = bez granice)


@dataclass
class Usage:
    input_tokens: int = 0
    output_tokens: int = 0


@dataclass
class AgentOutcome:
    summary: str
    files_changed: list[str]
    usage: Usage
    cost_usd: float | None = None     # ako ga agent zna točno (npr. nakon fallbacka); inače se računa


__all__ = ["AgentOutcome", "Controller", "FatalError", "RetriableError", "Step", "StepResult", "Usage"]


class StepAgent(Protocol):
    def execute(self, step: Step, model: str, feedback: str | None) -> AgentOutcome: ...


@dataclass
class StepResult:
    step_id: str
    status: str                 # "done" | "blocked"
    attempts: int
    model: str
    cost_usd: float
    reason: str = ""
    gate: GateResult | None = None


class Controller:
    def __init__(self, *, store: StateStore, logbook: Logbook, tracer: Tracer, gate: Gate,
                 max_cost_usd: float = 5.0, escalate_after: int = 2, clock=None) -> None:
        self.store = store
        self.logbook = logbook
        self.tracer = tracer
        self.gate = gate
        self.max_cost_usd = max_cost_usd
        self.escalate_after = escalate_after
        self.clock = clock

    def _set_step(self, step_id: str, **changes) -> None:
        state = self.store.load()
        st = state.steps.get(step_id) or StepState(id=step_id)
        for k, v in changes.items():
            setattr(st, k, v)
        state.steps[step_id] = st
        state.current_step = step_id if st.status == "in_progress" else state.current_step
        self.store.save(state, expected_version=state.version, by="controller",
                        reason=f"{step_id}: {st.status} (pokušaj {st.attempts})")

    def _check_dependencies(self, step: Step) -> None:
        state = self.store.load()
        missing = [d for d in step.depends_on if state.steps.get(d, StepState(id=d)).status != "done"]
        if missing:
            raise FatalError(f"ovisnosti nisu gotove: {', '.join(missing)}")

    def run_step(self, step: Step, agent: StepAgent) -> StepResult:
        budget_kwargs = {"max_attempts": step.max_attempts, "max_seconds": step.max_minutes * 60,
                         "max_cost_usd": self.max_cost_usd}
        if self.clock is not None:
            budget_kwargs["_clock"] = self.clock
        budget = Budget(**budget_kwargs)
        feedback: str | None = None
        model = step.model
        last_gate: GateResult | None = None
        reason = ""

        with self.tracer.span("step", step_id=step.id, agent=step.agent, base_model=step.model) as span:
            try:
                self._check_dependencies(step)
                while True:
                    attempt = budget.start_attempt()
                    model = models.model_for_attempt(step.model, attempt, self.escalate_after)
                    if model != step.model:
                        self.tracer.event("escalate", step_id=step.id, from_model=step.model, to_model=model)
                    self._set_step(step.id, status="in_progress", attempts=attempt, model=model)

                    with self.tracer.span("attempt", step_id=step.id, attempt=attempt, model=model) as att:
                        try:
                            outcome = agent.execute(step, model, feedback)
                        except RetriableError as e:
                            spent = getattr(e, "cost_usd", 0.0) or 0.0
                            budget.add_cost(spent)
                            att.update(ok=False, error_class="retriable", error=str(e), cost_usd=round(spent, 6))
                            feedback = f"prethodni pokušaj nije uspio (prolazna greška): {e}"
                            continue
                        except FatalError as e:
                            budget.add_cost(getattr(e, "cost_usd", 0.0) or 0.0)
                            raise
                        cost = (outcome.cost_usd if outcome.cost_usd is not None else
                                models.cost_usd(model, outcome.usage.input_tokens, outcome.usage.output_tokens))
                        budget.add_cost(cost)
                        att.update(cost_usd=round(cost, 6), files=outcome.files_changed,
                                   input_tokens=outcome.usage.input_tokens,
                                   output_tokens=outcome.usage.output_tokens)

                        # Green gate: (1) acceptance naredba koraka, (2) ako je bila filtrirana,
                        # cijeli testni skup — svi niži testovi moraju i dalje prolaziti.
                        gates = [(step.gate_command, step.gate_args, "acceptance")]
                        if step.gate_args:
                            gates.append(("test", [], "regression"))
                        for cmd, args, role in gates:
                            with self.tracer.span("gate", step_id=step.id, command=cmd, args=args, role=role) as g:
                                last_gate = self.gate.run(cmd, args)
                                g.update(ok=last_gate.passed, returncode=last_gate.returncode,
                                         timed_out=last_gate.timed_out, gate_duration_s=last_gate.duration_s)
                            if not last_gate.passed:
                                break
                        if last_gate.passed:
                            att.update(ok=True)
                            return self._finish_green(step, model, budget, outcome, last_gate, span)
                        att.update(ok=False, error_class="gate_red")
                        feedback = "GATE JE CRVEN. Izlaz:\n" + last_gate.output_tail
            except BudgetExceeded as e:
                reason = f"budžet potrošen ({e.kind}): {e}"
            except (FatalError, PolicyDenied) as e:
                reason = f"fatalno: {e}"

            return self._finish_blocked(step, model, budget, reason, last_gate, span)

    def _finish_green(self, step, model, budget, outcome, gate_result, span) -> StepResult:
        self._set_step(step.id, status="done", last_error=None)
        self._add_cost(budget.cost_usd)
        self.logbook.append(LogEntry(
            step_id=step.id, title=step.title, agent=step.agent, model=model, outcome="PASS",
            test_command=_gate_cmd(step), test_result="PASS", attempts=budget.attempts,
            files=outcome.files_changed, cost_usd=budget.cost_usd, notes=outcome.summary,
            run_id=self.tracer.run_id))
        span.update(ok=True, status="done", attempts=budget.attempts, cost_usd=round(budget.cost_usd, 6))
        return StepResult(step.id, "done", budget.attempts, model, budget.cost_usd, gate=gate_result)

    def _finish_blocked(self, step, model, budget, reason, gate_result, span) -> StepResult:
        self._set_step(step.id, status="blocked", last_error=reason)
        self._add_cost(budget.cost_usd)
        tail = gate_result.output_tail[-800:] if gate_result else ""
        self.logbook.append(LogEntry(
            step_id=step.id, title=step.title, agent=step.agent, model=model, outcome="BLOCKED — STOP & REPORT",
            test_command=_gate_cmd(step), test_result="FAIL" if gate_result else "nije pokrenut",
            attempts=budget.attempts, cost_usd=budget.cost_usd,
            notes=f"{reason}. Opcije: suziti korak, promijeniti sučelje, jači model ili odgoditi."
                  + (f" Zadnji izlaz gatea: {tail!r}" if tail else ""),
            run_id=self.tracer.run_id))
        span.update(ok=False, status="blocked", reason=reason, attempts=budget.attempts)
        return StepResult(step.id, "blocked", budget.attempts, model, budget.cost_usd, reason, gate_result)

    def _add_cost(self, usd: float) -> None:
        state = self.store.load()
        state.total_cost_usd = round(state.total_cost_usd + usd, 6)
        self.store.save(state, expected_version=state.version, by="controller", reason="trošak koraka")


def _gate_cmd(step: Step) -> str:
    return " ".join(["./gradlew", step.gate_command, *step.gate_args])
