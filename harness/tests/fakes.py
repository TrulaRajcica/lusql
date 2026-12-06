"""Lažni LLM backend za testove: vraća unaprijed skriptirane odgovore, bez mreže i bez troška."""

from __future__ import annotations

from dataclasses import dataclass, field
from types import SimpleNamespace

from harness.llm import LlmResponse, trace_llm


def text(t: str):
    return SimpleNamespace(type="text", text=t)


def tool(name: str, inp: dict, id: str | None = None):
    tool.n = getattr(tool, "n", 0) + 1
    return SimpleNamespace(type="tool_use", name=name, input=inp, id=id or f"tu_{tool.n}")


def reply(*blocks, stop="tool_use", model="claude-sonnet-5-5", it=1000, ot=200, cost=0.004, category=None):
    return LlmResponse(content=list(blocks), stop_reason=stop, model=model, requested_model=model,
                       input_tokens=it, output_tokens=ot, cost_usd=cost, refusal_category=category)


def phases():
    return [{"number": n, "title": f"Faza {n}", "goal": f"cilj {n}", "grade": "Pass" if n == 4 else "",
             "done_criteria": f"kriterij {n}"} for n in range(9)]


def step(id="S-001", phase=0, depends_on=(), model="claude-haiku-5-5", **kw):
    s = {"id": id, "phase": phase, "title": f"korak {id}", "goal": "cilj koraka", "agent": "build-agent",
         "model": model, "model_rationale": "mehanički", "files": [f"engine/{id}.txt"], "interface": "none",
         "depends_on": list(depends_on), "acceptance": "build prolazi", "gate_command": "build",
         "test_filter": "", "out_of_scope": "sve ostalo", "max_attempts": 2, "max_minutes": 10}
    s.update(kw)
    return s


def plan_reply(data: dict, cost=0.05, model="claude-opus-5-5"):
    import json
    return reply(text(json.dumps(data)), stop="end_turn", model=model, cost=cost)


@dataclass
class FakeBackend:
    script: list = field(default_factory=list)       # LlmResponse ili Exception po pozivu
    calls: list = field(default_factory=list)
    tracer: object = None

    def create(self, *, model, system, messages, tools=None, effort=None, output_schema=None, max_tokens=16000):
        # Snimka poruka u trenutku poziva (lista se kasnije dopunjuje).
        self.calls.append({"model": model, "system": system, "messages": list(messages),
                           "tools": tools, "output_schema": output_schema})
        if not self.script:
            raise AssertionError("FakeBackend: skripta je potrošena")
        item = self.script.pop(0)
        if isinstance(item, BaseException):
            raise item
        item.requested_model = model
        trace_llm(self.tracer, item)
        return item
