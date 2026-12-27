"""Faza održavanja: nakon što je gradnja gotova (faza 8 zatvorena), plan smije dodati fazu > 8 i korak u njoj
ide istim tijekom (step_start → gate → step_finish → phase_complete). Faze iz specifikacije se ne otvaraju."""

import pytest

from conftest import FakeGate
from fakes import phases, step
from harness.state import StateStore
from harness.workflow import LAST_PHASE, Workflow, WorkflowError

ODRZAVANJE = {"number": 9, "title": "Održavanje", "goal": "popravci nakon gradnje", "grade": "",
              "done_criteria": "cijeli build zelen"}


def _gotova_gradnja(project, gate):
    """Plan s fazama 0..8 i jednim gotovim korakom u fazi 8; stanje: faza 8 zatvorena (complete)."""
    for f in ("engine/S-801.txt", "engine/S-901.txt", "engine/S-701.txt"):
        (project / f).parent.mkdir(parents=True, exist_ok=True)
        (project / f).touch()
    w = Workflow(project, gate=gate)
    w.plan_save(phases(), [step("S-801", phase=8)], "prvi plan", "claude-opus-5-5")
    store = StateStore(project / "state")
    st = store.load()
    st.phase, st.phase_status = LAST_PHASE, "executing"
    store.save(st, expected_version=st.version, by="test", reason="faza 8 u izvršavanju")
    w.step_start("S-801")
    assert w.step_finish("S-801", "gotovo", ["engine/S-801.txt"])["status"] == "done"
    r = w.phase_complete()
    assert r["passed"] and r["phase_status"] == "complete" and r["next_phase"] == LAST_PHASE
    return w


def test_bez_faze_odrzavanja_gotova_gradnja_ostaje_zatvorena(project):
    w = _gotova_gradnja(project, FakeGate([True]))
    with pytest.raises(WorkflowError, match="nije u izvršavanju"):
        w.step_start("S-801")
    st = StateStore(project / "state").load()
    assert (st.phase, st.phase_status) == (LAST_PHASE, "complete")


def test_faza_odrzavanja_otvara_se_planom_i_zatvara_kroz_phase_gate(project):
    w = _gotova_gradnja(project, FakeGate([True]))
    r = w.plan_save(phases() + [ODRZAVANJE], [step("S-901", phase=9)], "održavanje: hash Gradle distribucije",
                    "claude-opus-5-5")
    assert (r["phase"], r["phase_status"]) == (9, "executing")
    assert "Održavanje nakon završene gradnje: otvorena faza 9" in (project / "LOG.md").read_text()
    w.step_start("S-901")
    assert w.step_finish("S-901", "gotovo", ["engine/S-901.txt"])["status"] == "done"
    done = w.phase_complete()
    assert done["passed"] and (done["next_phase"], done["phase_status"]) == (9, "complete")
    st = StateStore(project / "state").load()
    assert (st.phase, st.phase_status) == (9, "complete")


def test_korak_u_fazi_iz_specifikacije_ne_otvara_gotovu_gradnju(project):
    w = _gotova_gradnja(project, FakeGate([True]))
    r = w.plan_save(None, [step("S-701", phase=7)], "pokušaj vraćanja u fazu 7", "claude-opus-5-5")
    assert (r["phase"], r["phase_status"]) == (LAST_PHASE, "complete")
    with pytest.raises(WorkflowError):
        w.step_start("S-701")


def test_faza_odrzavanja_je_i_dalje_faza_po_fazu(project):
    """Crven gate u održavanju troši fix budžet kao i inače, a phase gate ne prolazi s otvorenim korakom."""
    w = _gotova_gradnja(project, FakeGate([True, True, False]))
    w.plan_save(phases() + [ODRZAVANJE], [step("S-901", phase=9)], "održavanje", "claude-opus-5-5")
    w.step_start("S-901")
    assert w.step_finish("S-901", "pokušaj", ["engine/S-901.txt"])["status"] == "in_progress"
    with pytest.raises(WorkflowError, match="nedovršene korake"):
        w.phase_complete()


ODRZAVANJE_10 = {"number": 10, "title": "Održavanje — staza B", "goal": "web konzola", "grade": "",
                 "done_criteria": "cijeli build zelen"}


def test_faza_odrzavanja_10_ima_cetveroznamenkaste_id_ove(project):
    """Faza > 9: id je S-<faza><dvije znamenke> (S-1001), sortira se iza S-901, a faza 10 se otvara nakon
    zatvorene faze 9 i zatvara kroz isti phase gate."""
    w = _gotova_gradnja(project, FakeGate([True, True, True, True, True]))
    for f in ("engine/S-1001.txt", "engine/S-1002.txt"):
        (project / f).touch()
    w.plan_save(phases() + [ODRZAVANJE], [step("S-901", phase=9)], "održavanje 9", "claude-opus-5-5")
    w.step_start("S-901")
    assert w.step_finish("S-901", "gotovo", ["engine/S-901.txt"])["status"] == "done"
    assert w.phase_complete()["phase_status"] == "complete"
    r = w.plan_save(phases() + [ODRZAVANJE, ODRZAVANJE_10],
                    [step("S-1001", phase=10), step("S-1002", phase=10, depends_on=["S-1001"])],
                    "održavanje 10", "claude-opus-5-5")
    assert (r["phase"], r["phase_status"], r["steps_in_phase"]) == (10, "executing", 2)
    ids = [s["id"] for s in w.plans.load().steps]
    assert ids == ["S-801", "S-901", "S-1001", "S-1002"]
    md = (project / "PLAN.md").read_text()
    assert md.index("### [x] S-901") < md.index("### [ ] S-1001") < md.index("### [ ] S-1002")
    w.step_start("S-1001")
    assert w.step_finish("S-1001", "gotovo", ["engine/S-1001.txt"])["status"] == "done"
    w.step_start("S-1002")
    assert w.step_finish("S-1002", "gotovo", ["engine/S-1002.txt"])["status"] == "done"
    done = w.phase_complete()
    assert done["passed"] and (done["next_phase"], done["phase_status"]) == (10, "complete")


@pytest.mark.parametrize("sid, faza, poruka", [
    ("S-1001", 1, "ne odgovara fazi"),       # S-1001 je faza 10, ne 1
    ("S-0101", 1, "mora biti oblika"),       # vodeća nula u fazi
    ("S-101", 10, "ne odgovara fazi"),
    ("S-10001", 10, "ne odgovara fazi"),     # to bi bila faza 100
    ("S-10", 0, "mora biti oblika"),
])
def test_id_koraka_mora_odgovarati_fazi(sid, faza, poruka):
    from harness.plan import PlanError, check_steps
    with pytest.raises(PlanError, match=poruka):
        check_steps([step(sid, phase=faza)], phases() + [ODRZAVANJE, ODRZAVANJE_10])
