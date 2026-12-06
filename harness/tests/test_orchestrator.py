import shutil
from pathlib import Path

import pytest

from conftest import FakeAgent, FakeGate
from fakes import FakeBackend, phases, plan_reply, step
from harness.errors import FatalError
from harness.orchestrator import Orchestrator
from harness.policy import PolicyDenied, ScriptedApprover
from harness.state import StateStore
from harness.trace import Tracer

SPEC = Path(__file__).resolve().parents[2] / "docs" / "spec" / "lusql.html"


@pytest.fixture
def root(tmp_path):
    (tmp_path / "docs" / "spec").mkdir(parents=True)
    shutil.copy(SPEC, tmp_path / "docs" / "spec" / "lusql.html")
    (tmp_path / "CLAUDE.md").write_text("# pravila")
    (tmp_path / "engine").mkdir()
    return tmp_path


def make(root, script, answers, gate_results=(True,)):
    approver = ScriptedApprover(list(answers))
    orch = Orchestrator(root, FakeBackend(list(script)), approver, tracer=Tracer(root / "runs", run_id="r"),
                        gate=FakeGate(list(gate_results)))
    return orch, approver


BOOT = {"phases": phases(), "steps": [step("S-001"), step("S-002", depends_on=["S-001"])], "notes": "n"}


def test_bootstrap_trazi_odobrenje_i_pise_plan(root):
    orch, approver = make(root, [plan_reply(BOOT)], [True])
    plan = orch.bootstrap()
    assert plan.version == 1 and len(approver.asked) == 1
    assert approver.asked[0][0].kind == "change_plan"
    md = (root / "PLAN.md").read_text()
    assert "### [ ] S-001" in md and "### [ ] S-002" in md
    assert "Bootstrap plana odobren" in (root / "LOG.md").read_text()
    s = StateStore(root / "state").load()
    assert (s.phase, s.phase_status) == (0, "executing")


def test_odbijen_bootstrap_ne_sprema_nista(root):
    orch, _ = make(root, [plan_reply(BOOT)], [False])
    with pytest.raises(PolicyDenied):
        orch.bootstrap()
    assert not (root / "state" / "plan.json").exists() and not (root / "PLAN.md").exists()


def test_bootstrap_samo_jednom(root):
    orch, _ = make(root, [plan_reply(BOOT)], [True])
    orch.bootstrap()
    with pytest.raises(FatalError, match="već postoji"):
        orch.bootstrap()


def test_puna_faza_do_zatvaranja_i_planiranje_sljedece(root):
    phase1 = {"steps": [step("S-101", phase=1, depends_on=["S-002"])], "notes": ""}
    orch, approver = make(root, [plan_reply(BOOT), plan_reply(phase1)], [True, True, True])
    orch.bootstrap()
    rep = orch.run(agent=FakeAgent())
    assert rep.done == ["S-001", "S-002"] and rep.phase_completed and rep.blocked is None
    s = StateStore(root / "state").load()
    assert (s.phase, s.phase_status) == (1, "planning")
    assert "### [x] S-001" in (root / "PLAN.md").read_text()
    assert [a.kind for a, _ in approver.asked] == ["change_plan", "complete_phase"]
    orch.plan_phase()
    assert "### [ ] S-101" in (root / "PLAN.md").read_text()
    assert StateStore(root / "state").load().phase_status == "executing"


def test_blokiran_korak_zaustavlja_fazu_pa_retry(root):
    orch, _ = make(root, [plan_reply(BOOT)], [True, True, True], gate_results=[False])
    orch.bootstrap()
    rep = orch.run(agent=FakeAgent())
    assert rep.blocked == "S-001" and rep.done == [] and not rep.phase_completed
    # ponovni run ne pokreće ništa dok čovjek ne odblokira
    rep2 = orch.run(agent=FakeAgent())
    assert rep2.blocked == "S-001" and "retry" in rep2.reason
    orch.gate.results = [True]
    orch.retry("S-001")
    rep3 = orch.run(agent=FakeAgent())
    assert rep3.done == ["S-001", "S-002"] and rep3.phase_completed


def test_resume_nakon_prekida(root):
    orch, _ = make(root, [plan_reply(BOOT)], [True, True])
    orch.bootstrap()
    store = StateStore(root / "state")
    s = store.load()                                         # glumimo proces ubijen usred S-001
    from harness.state import StepState
    s.steps["S-001"] = StepState("S-001", "in_progress", 1, "claude-haiku-5-5")
    store.save(s, expected_version=s.version, by="test", reason="prekid")
    orch2, _ = make(root, [], [True])                       # NOVI proces, isti direktorij
    rep = orch2.run(agent=FakeAgent())
    assert rep.done == ["S-001", "S-002"] and rep.phase_completed
    assert "Nastavak nakon prekida" in (root / "LOG.md").read_text()


def test_crven_phase_gate_ne_zatvara_fazu(root):
    orch, approver = make(root, [plan_reply(BOOT)], [True], gate_results=[True])
    orch.bootstrap()

    class Gate:                       # koraci zeleni, ali cijeli build na kraju crven
        calls = 0

        def run(self, name, args=None):
            from harness.gate import GateResult
            Gate.calls += 1
            ok = name != "build" or Gate.calls < 3
            return GateResult(name, ok, 0 if ok else 1, 0.1, "BUILD FAILED" if not ok else "ok")

    orch.gate = Gate()
    rep = orch.run(agent=FakeAgent())
    assert rep.done == ["S-001", "S-002"] and not rep.phase_completed
    assert StateStore(root / "state").load().phase == 0
    assert "Phase gate CRVEN" in (root / "LOG.md").read_text()
    assert [a.kind for a, _ in approver.asked] == ["change_plan"]          # zatvaranje nije ni ponuđeno


def test_odbijeno_zatvaranje_faze(root):
    orch, _ = make(root, [plan_reply(BOOT)], [True, False])
    orch.bootstrap()
    rep = orch.run(agent=FakeAgent())
    assert not rep.phase_completed and StateStore(root / "state").load().phase == 0


def test_run_prije_plana_nije_moguc(root):
    orch, _ = make(root, [], [])
    StateStore(root / "state").save(StateStore(root / "state").load(), expected_version=0, by="t", reason="i")
    with pytest.raises(FatalError, match="nije spremna"):
        orch.run(agent=FakeAgent())
