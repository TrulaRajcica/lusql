"""Popravci rupa G4 i G5 iz modela prijetnji (docs/prijetnje.md).

G4 — gornja granica troška koraka: opcionalno `max_cost_usd` u planu; step_finish zbraja trošak svih
     pokušaja i, kad je granica prijeđena, blokira korak (STOP & REPORT) umjesto novog pokušaja.
G5 — hook koji se ne može pokrenuti: omotač harness/bin/hook svaku grešku pokretanja (nema venva,
     ImportError, iznimka, rušenje) pretvara u izlazni kod 2, što je za PreToolUse odbijanje.
"""

import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

import pytest

from conftest import FakeGate
from fakes import phases, step
from harness import ci
from harness.plan import PlanError, PlanStore, check_steps, render_markdown, to_step
from harness.prompts import render_step
from harness.state import HarnessState, StateStore, StepState
from harness.trace import Tracer
from harness.workflow import Workflow, WorkflowError

REAL = Path(__file__).resolve().parents[2]
HARNESS = REAL / "harness"
WRAPPER = HARNESS / "bin" / "hook"


# --- G4: shema i validacija -------------------------------------------------

def test_koraci_bez_max_cost_usd_su_i_dalje_valjani(project):
    w = Workflow(project, gate=FakeGate([True]))
    w.plan_validate(phases(), [step("S-001")])                       # bez polja, kao svi stari koraci


def test_postojeci_plan_projekta_je_valjan():
    """Pravi state/plan.json mora ostati valjan (i shema i semantika).

    Koraci faza 0–9 planirani su prije G4 i nemaju max_cost_usd, pa moraju proći bez tog polja.
    Kasniji koraci (faza 10 nadalje) smiju ga imati, ali samo unutar granica politike.
    """
    from harness.plan import MAX_STEP_COST_USD, STEP_SCHEMA
    from harness.tools import validate
    store = PlanStore(REAL / "state", REAL / "PLAN.md")
    if not store.exists():
        pytest.skip("plan projekta ne postoji")
    plan = store.load()
    check_steps(plan.steps, plan.phases)
    for s in plan.steps:
        validate(STEP_SCHEMA, s, s["id"])
        cost = to_step(s).max_cost_usd
        if s["phase"] <= 9:
            assert cost is None, s["id"]
        elif cost is not None:
            assert 0 < cost <= MAX_STEP_COST_USD, s["id"]


@pytest.mark.parametrize("value", [0.5, 2, 100])
def test_max_cost_usd_dopusten(project, value):
    w = Workflow(project, gate=FakeGate([True]))
    _, steps = w.plan_validate(phases(), [step("S-001", max_cost_usd=value)])
    assert steps[0]["max_cost_usd"] == value and to_step(steps[0]).max_cost_usd == value


@pytest.mark.parametrize("value", [0, -1, 100.01, "5", True, None])
def test_max_cost_usd_neispravan(project, value):
    w = Workflow(project, gate=FakeGate([True]))
    with pytest.raises(WorkflowError, match="max_cost_usd"):
        w.plan_validate(phases(), [step("S-001", max_cost_usd=value)])


def test_check_steps_i_bez_sheme_odbija_los_budzet():
    with pytest.raises(PlanError, match="max_cost_usd"):
        check_steps([step("S-001", max_cost_usd=-3)], phases())


def _plan(s):
    from harness.plan import Plan
    return Plan(1, phases(), [s], [])


def _budget_line(md: str) -> str:
    return next(line for line in md.splitlines() if "fix budget" in line)


def test_budzet_se_vidi_u_planu_i_briefu():
    s = step("S-001", max_cost_usd=1.5)
    assert "2 pokušaja / 10 min / $1.5, zatim stop & report" in render_step(to_step(s))
    assert "10 min / $1.5, zatim stop & report" in _budget_line(render_markdown(_plan(s), HarnessState()))
    assert "$" not in _budget_line(render_markdown(_plan(step("S-001")), HarnessState()))
    assert "$" not in _budget_line(render_step(to_step(step("S-001"))))


def test_staro_stanje_bez_troska_koraka_se_ucitava():
    st = HarnessState.from_json({"steps": {"S-001": {"id": "S-001", "status": "done", "attempts": 1}}})
    assert st.steps["S-001"].cost_usd == 0.0


# --- G4: step_finish ---------------------------------------------------------

@pytest.fixture
def wf(project):
    def make(results, **kw):
        s = step("S-001", **kw)
        for f in s["files"]:
            (project / f).parent.mkdir(parents=True, exist_ok=True)
            (project / f).touch()
        w = Workflow(project, gate=FakeGate(list(results)))
        w.plan_save(phases(), [s], "plan", "claude-opus-5-5")
        return w
    return make


def spend(project, attempt, cost, step_id="S-001"):
    """Ono što hook SubagentStop zapisuje: trošak sub-agenta uz korak i pokušaj."""
    Tracer(project / "runs", run_id="sess").event("subagent.stop", step_id=step_id, attempt=attempt,
                                                 cost_usd=cost, run_id="sess", agent_type="build-agent")


def log(project):
    return (project / "LOG.md").read_text()


def test_crven_gate_preko_budzeta_blokira_umjesto_novog_pokusaja(wf, project):
    w = wf([False], max_attempts=5, max_cost_usd=1.0)
    w.step_start("S-001")
    spend(project, 1, 1.25)
    r = w.step_finish("S-001", "pokušao", [])
    assert r["status"] == "blocked" and r["stop"] is True and r["passed"] is False
    assert "budžet koraka prekoračen" in r["message"] and "budžet koraka prekoračen" in r["budget_exceeded"]
    st = StateStore(project / "state").load()
    assert st.steps["S-001"].status == "blocked" and st.steps["S-001"].attempts == 1
    assert st.steps["S-001"].cost_usd == pytest.approx(1.25) and st.total_cost_usd == pytest.approx(1.25)
    assert "BLOCKED — STOP & REPORT" in log(project) and "budžet koraka prekoračen" in log(project)
    with pytest.raises(WorkflowError, match="step_retry"):                # nema novog pokušaja bez čovjeka
        w.step_start("S-001")


def test_trosak_se_zbraja_preko_pokusaja(wf, project):
    w = wf([False], max_attempts=5, max_cost_usd=1.0)
    w.step_start("S-001")
    spend(project, 1, 0.4)
    r = w.step_finish("S-001", "prvi", [])
    assert r["status"] == "in_progress" and r["attempts_left"] == 4     # 0.4 < 1.0: popravak je dopušten
    w.step_start("S-001")
    spend(project, 2, 0.7)
    r = w.step_finish("S-001", "drugi", [])
    assert r["status"] == "blocked" and "$1.1000" in r["message"]         # 0.4 + 0.7 > 1.0
    assert StateStore(project / "state").load().steps["S-001"].cost_usd == pytest.approx(1.1)


def test_zeleni_korak_preko_budzeta_ostaje_gotov_uz_upozorenje(wf, project):
    w = wf([True], max_cost_usd=0.5)
    w.step_start("S-001")
    spend(project, 1, 0.9)
    r = w.step_finish("S-001", "gotovo", [])
    assert r["status"] == "done" and "budžet koraka prekoračen" in r["budget_exceeded"]
    assert "UPOZORENJE: budžet koraka prekoračen" in log(project)


def test_unutar_budzeta_nema_upozorenja(wf, project):
    w = wf([True], max_cost_usd=2.0)
    w.step_start("S-001")
    spend(project, 1, 0.3)
    r = w.step_finish("S-001", "gotovo", [])
    assert r["status"] == "done" and "budget_exceeded" not in r and r["step_cost_usd"] == pytest.approx(0.3)


def test_bez_granice_trosak_ne_blokira(wf, project):
    w = wf([False], max_attempts=3)
    w.step_start("S-001")
    spend(project, 1, 500.0)
    r = w.step_finish("S-001", "skupo", [])
    assert r["status"] == "in_progress"


def test_step_start_ne_pocinje_pokusaj_kad_je_budzet_potrosen(wf, project):
    w = wf([False], max_attempts=5, max_cost_usd=1.0)
    w.step_start("S-001")
    s = StateStore(project / "state")
    st = s.load()
    st.steps["S-001"].cost_usd = 1.0                  # npr. stanje iz prekinute sesije
    s.save(st, expected_version=st.version, by="test", reason="test")
    r = w.step_start("S-001")                         # korak je u tijeku, ali novi pokušaj se ne smije početi
    assert r["status"] == "blocked" and "budžet koraka prekoračen" in r["message"]


def test_step_retry_uz_covjeka_daje_novi_budzet(wf, project):
    w = wf([False, True], max_attempts=5, max_cost_usd=1.0)
    w.step_start("S-001")
    spend(project, 1, 1.5)
    assert w.step_finish("S-001", "x", [])["status"] == "blocked"
    w.step_retry("S-001", "čovjek je odobrio novi budžet")
    assert StateStore(project / "state").load().steps["S-001"].cost_usd == 0.0
    w.step_start("S-001")
    assert w.step_finish("S-001", "y", [])["status"] == "done"


def test_step_block_pribraja_trosak_koraku(wf, project):
    w = wf([False], max_cost_usd=3.0)
    w.step_start("S-001")
    spend(project, 1, 0.2)
    w.step_block("S-001", "nejasno sučelje", "potpis metode")
    assert StateStore(project / "state").load().steps["S-001"].cost_usd == pytest.approx(0.2)


# --- G5: omotač hookova ------------------------------------------------------

def make_root(tmp_path, python: str | None = "real") -> Path:
    """Projekt s kopijom omotača i lažnim harness/.venv/bin/python (ili bez njega)."""
    root = tmp_path / "proj"
    (root / "harness" / "bin").mkdir(parents=True)
    (root / "state").mkdir()
    (root / "runs").mkdir()
    StateStore(root / "state").save(HarnessState(), expected_version=0, by="test", reason="init")
    shutil.copy(WRAPPER, root / "harness" / "bin" / "hook")
    if python is not None:
        venv = root / "harness" / ".venv" / "bin"
        venv.mkdir(parents=True)
        body = f'exec "{sys.executable}" "$@"\n' if python == "real" else python
        (venv / "python").write_text("#!/bin/sh\n" + body)
        (venv / "python").chmod(0o755)
    return root


def run_hook(root, event, payload=None, *, pythonpath=str(HARNESS), project_dir=True, argv=None):
    env = {"PATH": "/usr/bin:/bin", "PYTHONPATH": pythonpath}
    if project_dir:
        env["CLAUDE_PROJECT_DIR"] = str(root)
    cmd = argv or ["/bin/sh", str(root / "harness" / "bin" / "hook"), *([event] if event else [])]
    return subprocess.run(cmd, input=json.dumps(payload or {"session_id": "s"}), capture_output=True, cwd=root,
                          text=True, env=env, timeout=60)


def pre(tool, **inp):
    return {"session_id": "s", "hook_event_name": "PreToolUse", "tool_name": tool, "tool_input": inp, "cwd": "/"}


def test_omotac_prosljeduje_odluku_hooka(tmp_path):
    root = make_root(tmp_path)
    r = run_hook(root, "PreToolUse", pre("Write", file_path="LOG.md", content="x"))
    assert r.returncode == 0, r.stderr
    out = json.loads(r.stdout)["hookSpecificOutput"]
    assert out["permissionDecision"] == "deny"
    trace = [json.loads(line) for line in (root / "runs" / "s.jsonl").read_text().splitlines()]
    assert trace[-1]["kind"] == "policy" and trace[-1]["decision"] == "deny"


def test_omotac_bez_odluke_ne_ispisuje_nista(tmp_path):
    root = make_root(tmp_path)
    r = run_hook(root, "PostToolUse", {**pre("Read", file_path="docs/x.md"), "tool_response": {}})
    assert r.returncode == 0 and r.stdout == ""


@pytest.mark.parametrize("event", ["PreToolUse", "PostToolUse", "SubagentStart", "SessionStart", "Stop",
                                   "SubagentStop"])
def test_bez_venva_izlazni_kod_2(tmp_path, event):
    root = make_root(tmp_path, python=None)
    r = run_hook(root, event, pre("Write", file_path="engine/A.java"))
    assert r.returncode == 2 and r.stdout == ""
    assert "nema Python interpretera" in r.stderr and "fail-closed" in r.stderr


def test_import_error_izlazni_kod_2(tmp_path):
    root = make_root(tmp_path)
    broken = tmp_path / "broken" / "harness"
    broken.mkdir(parents=True)
    (broken / "__init__.py").write_text("raise ImportError('pokvaren harness')\n")
    r = run_hook(root, "PreToolUse", pre("Write", file_path="engine/A.java"), pythonpath=str(broken.parent))
    assert r.returncode == 2 and r.stdout == ""
    assert "pokvaren harness" in r.stderr and "izlaznim kodom 1" in r.stderr


def test_iznimka_u_hooku_izlazni_kod_2(tmp_path):
    root = make_root(tmp_path)
    bad = tmp_path / "bad" / "harness"
    bad.mkdir(parents=True)
    (bad / "__init__.py").write_text("")
    (bad / "hooks.py").write_text("raise RuntimeError('hook pukao')\n")
    r = run_hook(root, "PreToolUse", pre("Write", file_path="engine/A.java"), pythonpath=str(bad.parent))
    assert r.returncode == 2 and "hook pukao" in r.stderr


@pytest.mark.parametrize("body,code", [
    ("echo '{\"hookSpecificOutput\": {\"permissionDecision\": \"allow\"}}'; exit 1\n", "1"),
    ("exit 3\n", "3"),
    ("kill -9 $$\n", "137"),
])
def test_svaki_neuspjeh_interpretera_je_2_i_stdout_se_ne_prosljeduje(tmp_path, body, code):
    root = make_root(tmp_path, python=body)
    r = run_hook(root, "PreToolUse", pre("Write", file_path="engine/A.java"))
    assert r.returncode == 2 and r.stdout == "" and f"izlaznim kodom {code}" in r.stderr


def test_interpreter_koji_nije_izvrsan(tmp_path):
    root = make_root(tmp_path)
    (root / "harness" / ".venv" / "bin" / "python").chmod(0o644)
    assert run_hook(root, "PreToolUse", pre("Read", file_path="x")).returncode == 2


@pytest.mark.parametrize("event", ["", "Pre;rm", "../x"])
def test_neispravan_dogadaj(tmp_path, event):
    root = make_root(tmp_path)
    r = run_hook(root, event)
    assert r.returncode == 2


def test_stop_ne_ulazi_u_petlju(tmp_path):
    """Izlaz 2 za Stop odgađa zaustavljanje; drugi put (stop_hook_active) omotač pušta sesiju da stane."""
    root = make_root(tmp_path, python=None)
    assert run_hook(root, "Stop", {"session_id": "s", "stop_hook_active": False}).returncode == 2
    r = run_hook(root, "Stop", {"session_id": "s", "stop_hook_active": True})
    assert r.returncode == 0 and "već prijavljeno" in r.stderr
    assert run_hook(root, "SubagentStop", {"session_id": "s", "stop_hook_active": True}).returncode == 0
    # za ostale događaje stop_hook_active ne mijenja ništa
    assert run_hook(root, "PreToolUse", {"session_id": "s", "stop_hook_active": True}).returncode == 2


def test_omotac_nalazi_projekt_i_bez_claude_project_dir(tmp_path):
    root = make_root(tmp_path, python=None)
    r = run_hook(root, "PreToolUse", project_dir=False)
    assert r.returncode == 2 and str(root / "harness" / ".venv" / "bin" / "python") in r.stderr


# --- G5: konfiguracija -------------------------------------------------------

def settings_commands() -> dict[str, str]:
    s = json.loads((REAL / ".claude" / "settings.json").read_text())
    return {ev: m["hooks"][0]["command"] for ev, ms in s["hooks"].items() for m in ms}


def test_svi_hookovi_idu_kroz_omotac():
    cmds = settings_commands()
    assert set(cmds) == set(ci.REQUIRED_HOOKS)
    for ev, c in cmds.items():
        assert "harness/bin/hook" in c and ".venv" not in c and "harness.hooks" not in c, c
        assert c.endswith("|| exit 2") == (ev not in ("Stop", "SubagentStop")), c


def _sh(command, root, payload):
    return subprocess.run(["/bin/sh", "-c", command], input=json.dumps(payload), capture_output=True, text=True, cwd=root,
                          env={"PATH": "/usr/bin:/bin", "PYTHONPATH": str(HARNESS), "CLAUDE_PROJECT_DIR": str(root)},
                          timeout=60)


def test_naredba_iz_postavki_s_ispravnim_harnessom(tmp_path):
    root = make_root(tmp_path)
    r = _sh(settings_commands()["PreToolUse"], root, pre("Edit", file_path="state/state.json"))
    assert r.returncode == 0 and json.loads(r.stdout)["hookSpecificOutput"]["permissionDecision"] == "deny"


def test_naredba_iz_postavki_bez_omotaca_blokira(tmp_path):
    """I kad nedostaje sam omotač, "|| exit 2" u postavkama daje izlazni kod 2."""
    root = tmp_path / "prazno"
    root.mkdir()
    cmds = settings_commands()
    for ev in ("PreToolUse", "PostToolUse", "SubagentStart", "SessionStart"):
        assert _sh(cmds[ev], root, pre("Read", file_path="x")).returncode == 2, ev


def test_omotac_je_izvrsan_i_posix():
    assert os.access(WRAPPER, os.X_OK)
    assert WRAPPER.read_text().startswith("#!/bin/sh\n")
    subprocess.run(["/bin/sh", "-n", str(WRAPPER)], check=True)


@pytest.mark.parametrize("mutate,expected", [
    (lambda s: s["hooks"]["PreToolUse"][0]["hooks"][0].update(
        command='"$CLAUDE_PROJECT_DIR"/harness/.venv/bin/python -m harness.hooks PreToolUse'), "hook PreToolUse"),
    (lambda s: s["hooks"]["PostToolUse"][0]["hooks"][0].update(
        command='/bin/sh "$CLAUDE_PROJECT_DIR/harness/bin/hook" PostToolUse'), "hook PostToolUse"),
    (lambda s: s["hooks"]["SessionStart"][0]["hooks"][0].update(
        command='/bin/sh "$CLAUDE_PROJECT_DIR/harness/bin/hook" Stop || exit 2'), "hook SessionStart"),
])
def test_ci_pada_bez_omotaca(tmp_path, mutate, expected):
    root = tmp_path / "r"
    (root / ".claude").mkdir(parents=True)
    (root / "harness" / "bin").mkdir(parents=True)
    shutil.copy(WRAPPER, root / "harness" / "bin" / "hook")
    s = json.loads((REAL / ".claude" / "settings.json").read_text())
    (root / ".claude" / "settings.json").write_text(json.dumps(s))
    assert "fail-closed" in ci.check_policy(root)
    mutate(s)
    (root / ".claude" / "settings.json").write_text(json.dumps(s))
    with pytest.raises(ci.CheckFailed, match=expected):
        ci.check_policy(root)


def test_ci_pada_kad_omotac_nedostaje(tmp_path):
    root = tmp_path / "r"
    (root / ".claude").mkdir(parents=True)
    shutil.copy(REAL / ".claude" / "settings.json", root / ".claude" / "settings.json")
    with pytest.raises(ci.CheckFailed, match="omotač harness/bin/hook"):
        ci.check_policy(root)
