import pytest

from fakes import FakeBackend, phases, plan_reply, reply, step, text
from harness.errors import FatalError
from harness.plan import (BOOTSTRAP_SCHEMA, Plan, PlanError, PlanStore, check_steps, parse_model_json,
                          render_markdown, to_step)
from harness.planner import Planner, spec_text
from harness.state import HarnessState, StepState


# --- validacija koraka ----------------------------------------------------

def test_valjani_koraci_prolaze():
    check_steps([step("S-001"), step("S-002", depends_on=["S-001"])], phases())


@pytest.mark.parametrize("bad,msg", [
    (step("S-1"), "oblika"),
    (step("S-101", phase=0), "ne odgovara fazi"),
    (step("S-001", files=["harness/x.py"]), "izvan engine"),
    (step("S-001", files=["engine/../harness/x.py"]), "izvan engine"),
    (step("S-001", files=[]), "datoteke"),
    (step("S-001", depends_on=["S-009"]), "nepoznatom"),
    (step("S-001", max_attempts=50), "max_attempts"),
    (step("S-001", max_minutes=600), "max_minutes"),
    (step("S-001", gate_command="test", test_filter="x; rm -rf /"), "test_filter"),
    (step("S-001", gate_command="build", test_filter="*X"), "test_filter"),
    (step("S-001", acceptance="  "), "obavezni"),
])
def test_nevaljani_koraci_se_odbijaju(bad, msg):
    with pytest.raises(PlanError, match=msg):
        check_steps([bad], phases())


def test_ovisnost_o_kasnijem_koraku_odbijena():
    with pytest.raises(PlanError):
        check_steps([step("S-001", depends_on=["S-002"]), step("S-002")], phases())


def test_dupli_id_odbijen():
    with pytest.raises(PlanError, match="dupli"):
        check_steps([step("S-001"), step("S-001")], phases())


def test_shema_odbija_nepoznatog_agenta_i_model():
    with pytest.raises(PlanError):
        parse_model_json('{"phases": [], "steps": [], "notes": "", "extra": 1}', BOOTSTRAP_SCHEMA)
    import json
    bad = {"phases": phases(), "steps": [step(model="gpt-4")], "notes": ""}
    with pytest.raises(PlanError):
        parse_model_json(json.dumps(bad), BOOTSTRAP_SCHEMA)


def test_to_step_filter_postaje_argument_gatea():
    s = to_step(step("S-101", phase=1, gate_command="test", test_filter="*TypeTest"))
    assert s.gate_command == "test" and s.gate_args == ["--tests", "*TypeTest"]
    assert to_step(step()).gate_args == []


# --- spremanje i PLAN.md --------------------------------------------------

def test_spremanje_vodi_povijest_i_render(tmp_path):
    ps = PlanStore(tmp_path, tmp_path / "PLAN.md")
    plan = ps.save(Plan(0, phases(), [step("S-001"), step("S-002")], []), approved_by="human",
                   change="bootstrap", run_id="r1", model="claude-opus-5-5")
    assert plan.version == 1 and ps.load().history[0]["approved_by"] == "human"
    state = HarnessState(steps={"S-001": StepState("S-001", "done", 1),
                                "S-002": StepState("S-002", "blocked", 2, last_error="gate crven")})
    md = render_markdown(ps.load(), state)
    assert "### [x] S-001" in md and "### [!] S-002" in md and "BLOKIRANO:** gate crven" in md
    assert "| 1 | bootstrap | human | claude-opus-5-5 | r1 |" in md


# --- planer -----------------------------------------------------------------

def test_bootstrap_vraca_valjan_plan():
    data = {"phases": phases(), "steps": [step("S-001"), step("S-002", depends_on=["S-001"])], "notes": "ok"}
    backend = FakeBackend([plan_reply(data)])
    out = Planner(backend).bootstrap("SPEC", "PRAVILA")
    assert [s["id"] for s in out["steps"]] == ["S-001", "S-002"]
    call = backend.calls[0]
    assert call["model"] == "claude-opus-5-5" and call["output_schema"] is BOOTSTRAP_SCHEMA
    assert "SPEC" in call["messages"][0]["content"] and "PODACI" in call["system"]


def test_planer_ispravlja_nevaljan_plan_jednom():
    bad = {"phases": phases(), "steps": [step("S-101", phase=1)], "notes": ""}      # bootstrap mora biti Faza 0
    good = {"phases": phases(), "steps": [step("S-001")], "notes": ""}
    backend = FakeBackend([plan_reply(bad), plan_reply(good)])
    p = Planner(backend)
    assert p.bootstrap("S", "R")["steps"][0]["id"] == "S-001"
    assert "nije prošao validaciju" in backend.calls[1]["messages"][-1]["content"]
    assert p.cost_usd == pytest.approx(0.10)


def test_planer_odustaje_nakon_max_pokusaja():
    backend = FakeBackend([reply(text("nije json"), stop="end_turn")] * 2)
    with pytest.raises(FatalError, match="valjan plan"):
        Planner(backend, max_tries=2).bootstrap("S", "R")


def test_planer_trazi_sve_faze():
    data = {"phases": phases()[:5], "steps": [step()], "notes": ""}
    with pytest.raises(FatalError):
        Planner(FakeBackend([plan_reply(data)] * 2)).bootstrap("S", "R")


def test_plan_faze_gradi_na_postojecim_koracima():
    plan = Plan(1, phases(), [step("S-001")], [])
    data = {"steps": [step("S-101", phase=1, depends_on=["S-001"])], "notes": ""}
    backend = FakeBackend([plan_reply(data)])
    out = Planner(backend).plan_phase(1, plan, "S", "R", "engine/a.txt", "LOG")
    assert out["steps"][0]["id"] == "S-101"
    assert "engine/a.txt" in backend.calls[0]["messages"][0]["content"]


def test_spec_text_iz_htmla(tmp_path):
    p = tmp_path / "s.html"
    p.write_text("<html><style>x{}</style><h1>Naslov</h1><p>Prvi <b>odlomak</b></p><script>bad()</script></html>")
    t = spec_text(p)
    assert "Naslov" in t and "Prvi odlomak" in t and "bad()" not in t and "x{}" not in t


def test_pravi_spec_se_ucitava():
    from pathlib import Path
    spec = Path(__file__).resolve().parents[2] / "docs" / "spec" / "lusql.html"
    t = spec_text(spec)
    assert "Grading tiers" in t and "ALTER TABLE" in t and len(t) > 20_000
