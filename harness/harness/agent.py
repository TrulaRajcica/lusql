"""LLM sub-agent: petlja model → alati → opažanje, ograničena brojem poteza.

Jedan poziv execute() = jedan pokušaj koraka. Završava kad agent pozove finish (uspjeh) ili
report_blocked (FatalError — ponovni pokušaj ne pomaže), a prekida se kao RetriableError ako
potroši poteze, ako je odgovor odrezan (max_tokens), te kao FatalError ako model odbije zahtjev.
Povijest poruka se samo dopunjuje (append-only), nikad ne uređuje.
"""

from __future__ import annotations

from typing import Callable

from .controller import AgentOutcome, Step, Usage
from .errors import FatalError, RetriableError
from .llm import LlmBackend
from .prompts import SUB_AGENT_SYSTEM, step_user_message
from .tools import Toolbox

NUDGE = "Korak još nije zatvoren. Nastavi alatima; kad acceptance test prolazi pozovi finish, inače report_blocked."


class LlmStepAgent:
    def __init__(self, backend: LlmBackend, toolbox_factory: Callable[[], Toolbox], *,
                 max_turns: int = 30, tracer=None) -> None:
        self.backend = backend
        self.toolbox_factory = toolbox_factory
        self.max_turns = max_turns
        self.tracer = tracer

    def execute(self, step: Step, model: str, feedback: str | None) -> AgentOutcome:
        toolbox = self.toolbox_factory()
        tools = toolbox.definitions()
        messages: list[dict] = [{"role": "user", "content": step_user_message(step, feedback)}]
        usage = Usage()
        cost = 0.0

        def fail(cls, msg):
            e = cls(msg)
            e.cost_usd = cost        # kontroler potrošeno uračunava i kod neuspjelog pokušaja
            return e

        for turn in range(1, self.max_turns + 1):
            resp = self.backend.create(model=model, system=SUB_AGENT_SYSTEM, messages=messages, tools=tools)
            usage.input_tokens += resp.input_tokens + resp.cache_read_tokens + resp.cache_write_tokens
            usage.output_tokens += resp.output_tokens
            cost += resp.cost_usd

            if resp.stop_reason == "refusal":
                raise fail(FatalError, f"model je odbio zahtjev (kategorija: {resp.refusal_category})")
            if resp.stop_reason == "max_tokens":
                raise fail(RetriableError, "odgovor modela je odrezan (max_tokens)")

            messages.append({"role": "assistant", "content": resp.content})
            if resp.stop_reason == "pause_turn":
                continue

            tool_uses = [b for b in resp.content if getattr(b, "type", None) == "tool_use"]
            if not tool_uses:
                messages.append({"role": "user", "content": NUDGE})
                continue

            results, signal, signal_msg = [], None, ""
            for b in tool_uses:                      # svi rezultati u JEDNOJ user poruci
                r = toolbox.call(b.name, b.input)
                results.append({"type": "tool_result", "tool_use_id": b.id,
                                "content": r.to_content(), "is_error": not r.ok})
                if r.signal and signal is None:
                    signal, signal_msg = r.signal, r.message
            messages.append({"role": "user", "content": results})

            if signal == "finish":
                if self.tracer is not None:
                    self.tracer.event("agent.finish", step_id=step.id, turns=turn, files=toolbox.files_written)
                return AgentOutcome(summary=signal_msg, files_changed=list(toolbox.files_written),
                                    usage=usage, cost_usd=cost)
            if signal == "blocked":
                raise fail(FatalError, f"agent je prijavio blokadu: {signal_msg}")

        raise fail(RetriableError, f"agent nije zatvorio korak u {self.max_turns} poteza")
