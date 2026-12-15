"""Popravci rupa G1–G3 iz modela prijetnji (docs/prijetnje.md).

G1 — glavna sesija: pisanje u zaštićene putove iz koda interpretera i mreža iz ljuske/koda se odbijaju.
G2 — build konfiguracija traži čovjeka; čuvar testova ruši gate kad padne broj izvršenih ili raste broj
     preskočenih testova.
G3 — runs/ piše samo hook; LOG sidri hash tracea; CI otkriva i izmjenu i ponovno izračunat lanac.
"""

import json

import pytest

from conftest import FakeGate
from fakes import phases, step
from harness import ci, hooks
from harness.policy import Action, Decision, classify
from harness.state import StateStore
from harness.trace import Tracer, line_hash
from harness.workflow import Workflow


@pytest.fixture
def root(project, monkeypatch):
    monkeypatch.setenv("CLAUDE_PROJECT_DIR", str(project))
    return project


def main(tool, **inp):
    return hooks.decide({"session_id": "s", "tool_name": tool, "tool_input": inp, "cwd": "/"})[0]


def sub(tool, **inp):
    return hooks.decide({"session_id": "s", "tool_name": tool, "tool_input": inp, "cwd": "/",
                         "agent_id": "a1", "agent_type": "build-agent"})[0]


# --- G1 ---------------------------------------------------------------------

@pytest.mark.parametrize("cmd,expected", [
    ("python3 -c \"open('LOG.md','a').write('x')\"", "deny"),                     # zaobilaženje iz modela prijetnji
    ("python3 -c \"from pathlib import Path; Path('state/state.json').write_text('{}')\"", "deny"),
    ("node -e \"require('fs').appendFileSync('runs/s.jsonl','x')\"", "deny"),
    ("python3 - <<'EOF'\nimport os\nos.remove('engine/src/A.java')\nEOF", "deny"),
    ("python3 -c \"import urllib.request as u; u.urlopen('https://x')\"", "deny"),
    ("curl -s https://example.com", "deny"),
    ("cd /tmp && wget https://x/y", "deny"),
    ("ssh host ls", "deny"),
    # čitanje je dopušteno — ne smije postati lažna uzbuna
    ("python3 -c \"print(open('LOG.md').read()[:100])\"", None),
    ("python3 -c \"import json; print(json.load(open('state/state.json'))['version'])\"", None),
    ("python3 - <<'EOF'\nprint(open('PLAN.md').read().count('[x]'))\nEOF", None),
    ("git commit -m \"LOG.md i state/ ažurirani\"", None),
    ("echo 'curl je alat'", None),
])
def test_glavna_sesija_ljuska_i_kod(root, cmd, expected):
    assert main("Bash", command=cmd) == expected


def test_skripta_iz_datoteke_se_cita(root, tmp_path):
    bad = tmp_path / "zaobidi.py"
    bad.write_text("open('LOG.md', 'a').write('PASS\\n')\n")
    ok = tmp_path / "citaj.py"
    ok.write_text("print(open('LOG.md').read())\n")
    assert main("Bash", command=f"python3 {bad}") == "deny"
    assert main("Bash", command=f"cd /tmp && python3 -u {bad} --x") == "deny"
    assert main("Bash", command=f"python3 {ok}") is None


def test_mreza_alatima_nikome(root):
    assert main("WebSearch", query="x") == "deny"
    assert sub("WebSearch", query="x") == "deny"


def test_runs_pise_samo_hook(root):
    assert main("Write", file_path="runs/s.jsonl") == "deny"
    assert main("Edit", file_path=str(root / "runs" / "s.jsonl")) == "deny"
    assert main("Bash", command="echo '{}' >> runs/s.jsonl") == "deny"
    assert main("Bash", command="wc -l runs/*.jsonl") is None


# --- G2 ---------------------------------------------------------------------

@pytest.mark.parametrize("path", ["engine/build.gradle.kts", "engine/settings.gradle.kts",
                                  "engine/gradle/wrapper/gradle-wrapper.properties", "engine/gradle.properties"])
def test_build_konfiguracija_trazi_covjeka(root, path):
    assert classify(Action("write_file", path))[0] is Decision.APPROVE
    assert sub("Edit", file_path=path) == "ask"
    assert classify(Action("write_file", "engine/src/main/java/A.java"))[0] is Decision.AUTO


def test_build_konfiguracija_aktivnog_koraka_je_dopustena(root):
    (root / "engine").mkdir(exist_ok=True)
    (root / "engine" / "build.gradle.kts").touch()
    w = Workflow(root, gate=FakeGate([True]))
    w.plan_save(phases(), [step("S-001", files=["engine/build.gradle.kts"])], "plan", "claude-opus-5-5")
    w.step_start("S-001")
    assert sub("Edit", file_path="engine/build.gradle.kts") == "allow"


def junit(root, tests, skipped=0):
    d = root / "engine" / "build" / "test-results" / "test"
    d.mkdir(parents=True, exist_ok=True)
    for f in d.glob("*.xml"):
        f.unlink()
    (d / "TEST-A.xml").write_text(f'<?xml version="1.0"?>\n<testsuite name="A" tests="{tests}" skipped="{skipped}" '
                                  f'failures="0" errors="0"></testsuite>\n')


@pytest.fixture
def wf(root):
    steps = [step(f"S-00{i}", depends_on=[f"S-00{i - 1}"] if i > 1 else []) for i in (1, 2, 3)]
    for s in steps:
        (root / s["files"][0]).parent.mkdir(parents=True, exist_ok=True)
        (root / s["files"][0]).touch()
    w = Workflow(root, gate=FakeGate([True]))
    w.plan_save(phases(), steps, "plan", "claude-opus-5-5")
    return w


def test_cuvar_testova_pad_broja_izvrsenih(wf, root):
    junit(root, 10)
    wf.step_start("S-001")
    assert wf.step_finish("S-001", "ok", [])["passed"]
    assert StateStore(root / "state").load().tests_executed == 10
    junit(root, 8)                                            # npr. test { exclude '**/CatalogTest*' }
    wf.step_start("S-002")
    r = wf.step_finish("S-002", "ok", [])
    assert not r["passed"] and "pao je s 10 na 8" in r["output_tail"]
    s = StateStore(root / "state").load()
    assert s.tests_executed == 10 and "ČUVAR TESTOVA" in s.steps["S-002"].last_error
    junit(root, 12)                                           # popravljeno + novi test
    wf.step_start("S-002")
    assert wf.step_finish("S-002", "ok", [])["passed"]
    assert StateStore(root / "state").load().tests_executed == 12


def test_cuvar_testova_rast_preskocenih(wf, root):
    junit(root, 10)
    wf.step_start("S-001")
    wf.step_finish("S-001", "ok", [])
    junit(root, 11, skipped=1)                                # novi test, a stari @Disabled: izvršenih je isto
    wf.step_start("S-002")
    r = wf.step_finish("S-002", "ok", [])
    assert not r["passed"] and "preskočenih testova porastao je s 0 na 1" in r["output_tail"]


def test_cuvar_testova_na_zatvaranju_faze(root):
    (root / "engine").mkdir(exist_ok=True)
    (root / "engine" / "S-001.txt").touch()
    w = Workflow(root, gate=FakeGate([True]))
    w.plan_save(phases(), [step("S-001")], "plan", "claude-opus-5-5")
    junit(root, 5)
    w.step_start("S-001")
    w.step_finish("S-001", "ok", [])
    junit(root, 4)
    r = w.phase_complete()
    assert r["passed"] is False and "ČUVAR TESTOVA" in r["output_tail"]
    assert StateStore(root / "state").load().phase == 0


# --- G3 ---------------------------------------------------------------------

def test_log_sidri_trace_i_ci_otkriva_izmjenu(wf, root):
    t = Tracer(root / "runs", run_id="sess1")
    t.event("subagent.stop", step_id="S-001", attempt=1, cost_usd=0.5, run_id="sess1", agent_type="build-agent")
    t.event("tool", tool="mcp__lusql-harness__step_finish")
    wf.step_start("S-001")
    wf.step_finish("S-001", "ok", [])
    log = (root / "LOG.md").read_text()
    anchor = line_hash((root / "runs" / "sess1.jsonl").read_text().splitlines()[-1])[:16]
    assert f"- **run:** sess1@{anchor}" in log
    assert "1 sidara iz LOG-a potvrđeno" in ci.check_traces(root)

    p = root / "runs" / "sess1.jsonl"
    original = p.read_text()
    p.write_text(original.replace('"cost_usd": 0.5', '"cost_usd": 0.05'))      # obična izmjena → lanac
    with pytest.raises(ci.CheckFailed, match="lanac prekinut"):
        ci.check_traces(root)

    # "pametna" izmjena: lanac ponovno izračunat od početka → sidro iz LOG-a ga ne pozna
    p.unlink()
    forged = Tracer(root / "runs", run_id="sess1")
    for line in original.splitlines():
        rec = json.loads(line)
        if rec["kind"] == "subagent.stop":
            rec["cost_usd"] = 0.05
        forged.event(**{k: v for k, v in rec.items() if k not in ("ts", "run_id", "span_id", "parent_id", "prev")})
    assert ci.verify_chain(p.read_text().splitlines())[2] is None                # lanac je sam po sebi ispravan
    with pytest.raises(ci.CheckFailed, match="sidro sess1@"):
        ci.check_traces(root)
