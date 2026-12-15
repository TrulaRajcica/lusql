from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path

import pytest

from harness.controller import AgentOutcome, Controller, Step, Usage
from harness.gate import GateResult
from harness.logbook import Logbook
from harness.state import HarnessState, StateStore
from harness.trace import Tracer


@pytest.fixture(autouse=True)
def _bez_git_okoline(monkeypatch):
    """Git hook (pre-commit → CI → pytest) postavlja GIT_DIR, GIT_INDEX_FILE … Test koji zove git u privremenoj
    mapi bi ih naslijedio i pisao u PRAVI repozitorij. Dogodilo se 2026-12-15 u worktreeu: core.bare=true u
    dijeljenoj konfiguraciji i lažni commitovi "init" na grani. Zato svaki test radi bez GIT_* varijabli."""
    import os
    for k in list(os.environ):
        if k.startswith("GIT_"):
            monkeypatch.delenv(k, raising=False)


class FakeClock:
    def __init__(self) -> None:
        self.t = 0.0

    def __call__(self) -> float:
        return self.t

    def advance(self, s: float) -> None:
        self.t += s


@dataclass
class FakeGate:
    """Vraća unaprijed zadane ishode (True = zeleno) redom; zadnji se ponavlja."""
    results: list[bool]
    calls: list[tuple[str, list[str]]] = field(default_factory=list)

    def run(self, name: str, extra_args: list[str] | None = None) -> GateResult:
        self.calls.append((name, list(extra_args or [])))
        ok = self.results[min(len(self.calls) - 1, len(self.results) - 1)]
        return GateResult(name, ok, 0 if ok else 1, 0.01, "BUILD SUCCESSFUL" if ok else "TypeTest > accepts FAILED")


@dataclass
class FakeAgent:
    """Skriptirani sub-agent: po pokušaju vraća ishod ili baca zadanu iznimku."""
    script: list[object] = field(default_factory=list)
    calls: list[tuple[str, str, str | None]] = field(default_factory=list)

    def execute(self, step: Step, model: str, feedback: str | None) -> AgentOutcome:
        self.calls.append((step.id, model, feedback))
        item = self.script[min(len(self.calls) - 1, len(self.script) - 1)] if self.script else None
        if isinstance(item, BaseException):
            raise item
        return AgentOutcome(summary="napravljeno", files_changed=[f"engine/{step.id}.java"],
                            usage=Usage(input_tokens=10_000, output_tokens=2_000))


@pytest.fixture
def project(tmp_path: Path) -> Path:
    (tmp_path / "state").mkdir(exist_ok=True)
    (tmp_path / "runs").mkdir(exist_ok=True)
    store = StateStore(tmp_path / "state")
    store.save(HarnessState(), expected_version=0, by="test", reason="init")
    return tmp_path


@pytest.fixture
def make_controller(project: Path):
    def _make(gate, **kw) -> Controller:
        return Controller(
            store=StateStore(project / "state"),
            logbook=Logbook(project / "LOG.md", project / "state" / "log.sha256"),
            tracer=Tracer(project / "runs", run_id="test-run"),
            gate=gate,
            **kw,
        )
    return _make


def make_step(step_id: str = "S-101", **kw) -> Step:
    defaults = dict(
        id=step_id, title="Type enum", goal="Type enum postoji", agent="storage-agent",
        model="claude-sonnet-5-5", files=["engine/src/main/java/com/algebra/lusql/catalog/Type.java"],
        interface="enum Type", depends_on=[], acceptance="*TypeTest zelen",
        gate_args=["--tests", "*TypeTest"], max_attempts=3, max_minutes=15,
    )
    defaults.update(kw)
    return Step(**defaults)
