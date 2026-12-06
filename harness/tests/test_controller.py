from harness.controller import FatalError, RetriableError
from harness.policy import Action, Decision, PolicyDenied
from harness.state import StateStore, StepState

from conftest import FakeAgent, FakeClock, FakeGate, make_step


def kinds(controller):
    return [e["kind"] for e in controller.tracer.read()]


def test_zeleno_iz_prvog_pokusaja(project, make_controller):
    c = make_controller(FakeGate([True]))
    r = c.run_step(make_step(), FakeAgent())
    assert (r.status, r.attempts) == ("done", 1)
    st = StateStore(project / "state").load()
    assert st.steps["S-101"].status == "done" and st.total_cost_usd > 0
    log = (project / "LOG.md").read_text()
    assert "S-101" in log and "PASS" in log and "./gradlew test --tests *TypeTest" in log


def test_crveno_pa_zeleno_salje_feedback(project, make_controller):
    agent = FakeAgent()
    r = make_controller(FakeGate([False, True])).run_step(make_step(), agent)
    assert (r.status, r.attempts) == ("done", 2)
    assert agent.calls[0][2] is None
    assert "GATE JE CRVEN" in agent.calls[1][2] and "TypeTest" in agent.calls[1][2]


def test_iscrpljen_budzet_stane_i_prijavi_nikad_done(project, make_controller):
    c = make_controller(FakeGate([False]))
    r = c.run_step(make_step(max_attempts=3), FakeAgent())
    assert r.status == "blocked" and r.attempts == 3 and "attempts" in r.reason
    st = StateStore(project / "state").load().steps["S-101"]
    assert st.status == "blocked" and st.last_error
    assert "BLOCKED — STOP & REPORT" in (project / "LOG.md").read_text()


def test_eskalacija_na_jaci_model_nakon_dva_neuspjeha(project, make_controller):
    agent = FakeAgent()
    c = make_controller(FakeGate([False, False, True]))
    r = c.run_step(make_step(model="claude-sonnet-5-5"), agent)
    assert [m for _, m, _ in agent.calls] == ["claude-sonnet-5-5", "claude-sonnet-5-5", "claude-opus-5-5"]
    assert r.status == "done" and r.model == "claude-opus-5-5"
    assert "escalate" in kinds(c)


def test_prolazna_greska_se_ponavlja(project, make_controller):
    agent = FakeAgent(script=[RetriableError("rate limit"), None])
    r = make_controller(FakeGate([True])).run_step(make_step(), agent)
    assert (r.status, r.attempts) == ("done", 2)
    assert "prolazna" in agent.calls[1][2]


def test_fatalna_greska_odmah_staje(project, make_controller):
    agent = FakeAgent(script=[FatalError("sučelje nije specificirano")])
    gate = FakeGate([True])
    r = make_controller(gate).run_step(make_step(), agent)
    assert r.status == "blocked" and r.attempts == 1 and "fatalno" in r.reason
    assert gate.calls == []        # gate se nije ni pokrenuo


def test_policy_odbijanje_blokira_korak(project, make_controller):
    agent = FakeAgent(script=[PolicyDenied(Action("network"), Decision.DENY, "mreža")])
    r = make_controller(FakeGate([True])).run_step(make_step(), agent)
    assert r.status == "blocked" and "mreža" in r.reason


def test_neispunjene_ovisnosti_blokiraju(project, make_controller):
    agent = FakeAgent()
    r = make_controller(FakeGate([True])).run_step(make_step("S-102", depends_on=["S-101"]), agent)
    assert r.status == "blocked" and "S-101" in r.reason and agent.calls == []


def test_ispunjene_ovisnosti_propustaju(project, make_controller):
    store = StateStore(project / "state")
    s = store.load()
    s.steps["S-101"] = StepState(id="S-101", status="done", attempts=1)
    store.save(s, expected_version=s.version, by="test", reason="priprema")
    r = make_controller(FakeGate([True])).run_step(make_step("S-102", depends_on=["S-101"]), FakeAgent())
    assert r.status == "done"


def test_budzet_vremena_prekida_petlju(project, make_controller):
    clock = FakeClock()

    class SporiAgent(FakeAgent):
        def execute(self, step, model, feedback):
            clock.advance(10 * 60)
            return super().execute(step, model, feedback)

    r = make_controller(FakeGate([False]), clock=clock).run_step(make_step(max_minutes=15, max_attempts=5), SporiAgent())
    assert r.status == "blocked" and "time" in r.reason and r.attempts == 2


def test_trace_ima_stablo_koraka(project, make_controller):
    c = make_controller(FakeGate([False, True]))
    c.run_step(make_step(), FakeAgent())
    events = c.tracer.read()
    step_start = next(e for e in events if e["kind"] == "step.start")
    attempts = [e for e in events if e["kind"] == "attempt.start"]
    assert len(attempts) == 2 and all(a["parent_id"] == step_start["span_id"] for a in attempts)
    gate_starts = [e for e in events if e["kind"] == "gate.start"]
    assert {g["parent_id"] for g in gate_starts} == {a["span_id"] for a in attempts}
    attempt_ends = [e for e in events if e["kind"] == "attempt.end"]
    assert all("cost_usd" in e and "input_tokens" in e for e in attempt_ends)
