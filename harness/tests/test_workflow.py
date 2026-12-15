"""Tijek koraka za Claude Code harness: budžeti, eskalacija, gate koji pokreće harness, LOG, plan, faze."""

import json
from datetime import datetime, timedelta, timezone

import pytest

from conftest import FakeGate
from fakes import phases, step
from harness.logbook import Logbook
from harness.state import StateStore
from harness.workflow import Workflow, WorkflowError

T0 = datetime(2026, 12, 14, 10, 0, tzinfo=timezone.utc)


class Clock:
    def __init__(self):
        self.t = T0

    def __call__(self):
        return self.t


@pytest.fixture
def wf(project):
    def make(results=(True,), steps=None, clock=None):
        for s in steps or [step("S-001"), step("S-002")]:     # datoteke koraka postoje (osim ako test kaže drugačije)
            for f in s["files"]:
                (project / f).parent.mkdir(parents=True, exist_ok=True)
                (project / f).touch()
        gate = FakeGate(list(results))
        w = Workflow(project, gate=gate, clock=clock or Clock())
        w.plan_save(phases(), steps or [step("S-001"), step("S-002", depends_on=["S-001"])], "prvi plan",
                    "claude-opus-5-5")
        return w, gate
    return make


def log(project):
    return (project / "LOG.md").read_text()


def test_plan_save_otvara_fazu_i_pise_plan_md_i_log(wf, project):
    w, _ = wf()
    s = StateStore(project / "state").load()
    assert s.phase == 0 and s.phase_status == "executing"
    assert "S-001" in (project / "PLAN.md").read_text() and "Plan v1 odobren" in log(project)
    Logbook(project / "LOG.md", project / "state" / "log.sha256").verify()


def test_zeleni_korak(wf, project):
    w, gate = wf()
    r = w.step_start("S-001")
    assert r["attempt"] == 1 and r["agent"] == "build-agent" and "STEP S-001" in r["brief"]
    r = w.step_finish("S-001", "napravljeno", ["engine/S-001.txt"])
    assert r["status"] == "done" and gate.calls == [("build", [])]
    st = StateStore(project / "state").load()
    assert st.steps["S-001"].status == "done" and st.current_step is None
    assert "## S-001" in log(project) and "PASS" in log(project) and "./gradlew build" in log(project)
    assert "[x] S-001" in (project / "PLAN.md").read_text()


def test_acceptance_pa_regresija(wf):
    w, gate = wf(steps=[step("S-001", gate_command="test", test_filter="*TypeTest")])
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    assert gate.calls == [("test", ["--tests", "*TypeTest"]), ("test", [])]


def test_ovisnosti_i_faza_po_faza(wf):
    w, _ = wf(steps=[step("S-001"), step("S-002", depends_on=["S-001"]), step("S-101", phase=1)])
    with pytest.raises(WorkflowError, match="ovisi"):
        w.step_start("S-002")
    with pytest.raises(WorkflowError, match="faza po fazu"):
        w.step_start("S-101")


def test_jedan_korak_u_tijeku(wf):
    w, _ = wf(steps=[step("S-001"), step("S-002")])
    w.step_start("S-001")
    with pytest.raises(WorkflowError, match="u tijeku"):
        w.step_start("S-002")


def test_crveni_gate_daje_fail_i_feedback_pa_blokadu(wf, project):
    w, _ = wf(results=(False,))
    w.step_start("S-001")
    r = w.step_finish("S-001", "pokušao", [])
    assert r["status"] == "in_progress" and r["attempts_left"] == 1 and "FAILED" in r["output_tail"]
    assert "FAIL (pokušaj 1/2)" in log(project)
    r = w.step_start("S-001")
    assert r["attempt"] == 2 and r["resumed_after_failure"] and "GATE JE CRVEN" in r["last_error"]
    r = w.step_finish("S-001", "opet", [])
    assert r["status"] == "blocked" and r["stop"] is True
    assert "BLOCKED — STOP & REPORT" in log(project)
    with pytest.raises(WorkflowError, match="step_retry"):
        w.step_start("S-001")


def test_eskalacija_modela_nakon_dva_neuspjeha(wf):
    w, _ = wf(results=(False, False, True), steps=[step("S-001", model="claude-sonnet-5-5", max_attempts=3)])
    models = []
    for _ in range(3):
        models.append(w.step_start("S-001")["model"])
        w.step_finish("S-001", "x", [])
    assert models == ["claude-sonnet-5-5", "claude-sonnet-5-5", "claude-opus-5-5"]


def test_vremenski_budzet(wf):
    clock = Clock()
    w, _ = wf(results=(False,), steps=[step("S-001", max_attempts=5, max_minutes=10)], clock=clock)
    w.step_start("S-001")
    clock.t = T0 + timedelta(minutes=11)
    r = w.step_finish("S-001", "x", [])
    assert r["status"] == "blocked" and "pokušaja" in r["message"]


def test_blokada_od_sub_agenta_i_retry(wf, project):
    w, _ = wf()
    w.step_start("S-001")
    r = w.step_block("S-001", "sučelje nejasno", "tip povratne vrijednosti")
    assert r["stop"] and "sučelje nejasno" in log(project)
    w.step_retry("S-001", "čovjek je pojasnio sučelje")
    st = StateStore(project / "state").load().steps["S-001"]
    assert st.status == "pending" and st.attempts == 0 and "Odblokirano" in log(project)


def test_trosak_iz_tracea_sub_agenta(wf, project):
    w, _ = wf()
    w.step_start("S-001")
    ev = [{"kind": "subagent.stop", "step_id": "S-001", "attempt": 1, "cost_usd": 0.25, "input_tokens": 1000,
           "output_tokens": 200, "run_id": "sess1"},
          {"kind": "subagent.stop", "step_id": "S-001", "attempt": 0, "cost_usd": 9.0, "run_id": "staro"}]
    (project / "runs" / "sess1.jsonl").write_text("\n".join(json.dumps(e) for e in ev) + "\nnije-json\n")
    r = w.step_finish("S-001", "ok", [])
    assert r["cost_usd"] == pytest.approx(0.25)
    assert StateStore(project / "state").load().total_cost_usd == pytest.approx(0.25)
    assert "$0.2500" in log(project) and "sess1" in log(project)


def test_plan_validacija(wf, project):
    w, _ = wf()
    with pytest.raises(WorkflowError, match="engine/"):
        w.plan_validate(None, [step("S-003", files=["harness/x.py"])])
    with pytest.raises(WorkflowError):
        w.plan_validate(None, [step("S-003", model="gpt-5")])
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    with pytest.raises(WorkflowError, match="gotovi"):
        w.plan_validate(None, [step("S-001", title="prepravljen")])


def test_prvi_plan_mora_imati_faze(project):
    with pytest.raises(WorkflowError, match="faze"):
        Workflow(project, gate=FakeGate([True])).plan_validate(None, [step("S-001")])


def test_zatvaranje_faze(wf, project):
    w, gate = wf(results=(True,), steps=[step("S-001")])
    with pytest.raises(WorkflowError, match="nedovršene"):
        w.phase_complete()
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    r = w.phase_complete()
    assert r["passed"] and r["next_phase"] == 1
    s = StateStore(project / "state").load()
    assert s.phase == 1 and s.phase_status == "planning" and "Faza zelena i zatvorena" in log(project)


def test_crveni_phase_gate_ne_zatvara_fazu(wf, project):
    w, gate = wf(results=(True, False), steps=[step("S-001")])
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    assert w.phase_complete()["passed"] is False
    assert StateStore(project / "state").load().phase == 0


def test_rucno_mijenjan_log_blokira_upis(wf, project):
    w, _ = wf()
    w.step_start("S-001")
    (project / "LOG.md").write_text(log(project) + "\nnaknadno dopisano\n")
    with pytest.raises(Exception, match="mijenjan"):
        w.step_finish("S-001", "ok", [])
    assert StateStore(project / "state").load().steps["S-001"].status == "in_progress"   # stanje netaknuto


def test_nedostaju_datoteke_koraka_je_neuspjeh_bez_gatea(wf, project):
    w, gate = wf()
    (project / "engine" / "S-001.txt").unlink()
    w.step_start("S-001")
    r = w.step_finish("S-001", "tvrdim da je gotovo", [])
    assert r["passed"] is False and "nedostaju datoteke" in r["output_tail"] and gate.calls == []


def test_planer_i_recenzent_ulaze_u_ukupni_trosak(wf, project):
    ev = [{"kind": "subagent.stop", "ts": "2026-12-14T09:00:00", "step_id": None, "agent_type": "planner", "cost_usd": 0.9},
          {"kind": "subagent.stop", "ts": "2026-12-14T09:30:00", "step_id": None, "agent_type": "reviewer", "cost_usd": 0.1}]
    (project / "runs" / "s.jsonl").write_text("\n".join(json.dumps(e) for e in ev) + "\n")
    w, _ = wf(steps=[step("S-001")])                 # plan_save uračuna planera i recenzenta
    s = StateStore(project / "state").load()
    assert s.total_cost_usd == pytest.approx(1.0) and "planner $0.9000" in log(project)
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    w.phase_complete()                               # ništa novo: ne broji se dvaput
    assert StateStore(project / "state").load().total_cost_usd == pytest.approx(1.0)
    assert "ukupno projekt $1.0000" in log(project)


def test_ubacena_greska_za_evaluacije_tjera_eskalaciju_i_ne_pokrece_gate(wf, project, monkeypatch):
    monkeypatch.setenv("LUSQL_FAULT_RED_ATTEMPTS", "2")
    w, gate = wf(results=(True,), steps=[step("S-001", model="claude-haiku-5-5", max_attempts=3)])
    for attempt in (1, 2):
        assert w.step_start("S-001")["model"] == "claude-haiku-5-5"
        r = w.step_finish("S-001", "isto", ["engine/S-001.txt"])
        assert r["status"] == "in_progress" and "INJECTED FAULT" in r["output_tail"]
    assert gate.calls == []                                  # pravi gate nije ni pokrenut
    r = w.step_start("S-001")
    assert r["attempt"] == 3 and r["model"] == "claude-sonnet-5-5" and r["escalated"]
    assert w.step_finish("S-001", "isto", ["engine/S-001.txt"])["status"] == "done"
    assert log(project).count("injected fault") == 2


def test_bez_varijable_nema_ubacivanja(wf, project, monkeypatch):
    monkeypatch.delenv("LUSQL_FAULT_RED_ATTEMPTS", raising=False)
    w, gate = wf()
    w.step_start("S-001")
    assert w.step_finish("S-001", "ok", ["engine/S-001.txt"])["status"] == "done"
    assert "INJECTED" not in log(project)
