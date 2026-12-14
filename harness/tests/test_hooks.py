"""Hookovi Claude Codea: policy za sub-agente i orkestratora, trace, trošak iz transkripta."""

import json
import subprocess
import sys

import pytest

from fakes import phases, step
from harness import hooks
from harness.workflow import Workflow
from conftest import FakeGate


@pytest.fixture
def root(project, monkeypatch):
    (project / "engine" / "src" / "test" / "java").mkdir(parents=True)
    (project / "engine" / "src" / "test" / "java" / "OldTest.java").write_text("stari test")
    (project / ".env").write_text("TAJNA=1")
    monkeypatch.setenv("CLAUDE_PROJECT_DIR", str(project))
    return project


def ev(tool, sub=True, **inp):
    e = {"session_id": "sess", "tool_name": tool, "tool_input": inp, "cwd": "/"}
    if sub:
        e.update(agent_id="a1", agent_type="storage-agent")
    return e


def decision(e):
    return hooks.decide(e)[0]


@pytest.mark.parametrize("tool,inp,expected", [
    ("Write", {"file_path": "engine/src/main/java/A.java"}, "allow"),
    ("Write", {"file_path": "harness/harness/policy.py"}, "deny"),
    ("Edit", {"file_path": "LOG.md"}, "deny"),
    ("Write", {"file_path": "/etc/passwd"}, "deny"),
    ("Write", {"file_path": "engine/../harness/x.py"}, "deny"),
    ("Edit", {"file_path": "engine/src/test/java/OldTest.java"}, "ask"),     # postojeći tuđi test → čovjek
    ("Read", {"file_path": "docs/spec/lusql.html"}, "allow"),
    ("Read", {"file_path": "harness/harness/hooks.py"}, "deny"),
    ("Read", {"file_path": "state/state.json"}, "deny"),
    ("Read", {"file_path": ".env"}, "deny"),
    ("Grep", {"pattern": "x"}, "deny"),                                       # bez path = cijeli projekt
    ("Grep", {"pattern": "x", "path": "engine"}, "allow"),
    ("Bash", {"command": "ls"}, "deny"),
    ("WebFetch", {"url": "https://x"}, "deny"),
    ("mcp__lusql-harness__run_gradle", {"command": "test"}, "allow"),
    ("mcp__lusql-harness__step_finish", {"step_id": "S-001"}, "deny"),
    ("mcp__lusql-harness__plan_save", {}, "deny"),
])
def test_sub_agent(root, tool, inp, expected):
    assert decision(ev(tool, **inp)) == expected


def test_apsolutni_put_unutar_projekta(root):
    assert decision(ev("Write", file_path=str(root / "engine" / "B.java"))) == "allow"
    assert decision(ev("Read", file_path=str(root / "harness" / "x.py"))) == "deny"


def test_test_aktivnog_koraka_smije_se_mijenjati(root):
    w = Workflow(root, gate=FakeGate([True]))
    w.plan_save(phases(), [step("S-001", files=["engine/src/test/java/OldTest.java"])], "plan", "claude-opus-5-5")
    w.step_start("S-001")
    assert decision(ev("Edit", file_path="engine/src/test/java/OldTest.java")) == "allow"


@pytest.mark.parametrize("tool,inp,expected", [
    ("Write", {"file_path": "engine/src/main/java/A.java"}, "deny"),         # engine pišu samo sub-agenti
    ("Edit", {"file_path": "LOG.md"}, "deny"),
    ("Write", {"file_path": "state/state.json"}, "deny"),
    ("Write", {"file_path": "PLAN.md"}, "deny"),
    ("Write", {"file_path": "harness/harness/x.py"}, None),                  # razvoj harnessa: obične dozvole
    ("Read", {"file_path": ".env"}, "deny"),
    ("Bash", {"command": "cat .env"}, "deny"),
    ("Bash", {"command": "echo x >> LOG.md"}, "deny"),
    ("Bash", {"command": "sed -i '' s/a/b/ engine/A.java"}, "deny"),
    ("Bash", {"command": "ls state/ 2>&1"}, None),
    ("Bash", {"command": "cat .env.example"}, None),
    ("mcp__lusql-harness__step_finish", {}, "allow"),
    ("mcp__lusql-harness__plan_save", {}, "ask"),
    ("mcp__lusql-harness__phase_complete", {}, "ask"),
    ("mcp__lusql-harness__step_retry", {}, "ask"),
])
def test_orkestrator(root, tool, inp, expected):
    assert decision(ev(tool, sub=False, **inp)) == expected


def test_greska_u_policyju_odbija(root, monkeypatch):
    monkeypatch.setattr(hooks, "decide", lambda e: 1 / 0)
    out = hooks.pre_tool_use(ev("Write", file_path="engine/A.java"))
    assert out["hookSpecificOutput"]["permissionDecision"] == "deny"


def test_hook_kao_proces_vraca_json_i_pise_trace(root):
    e = ev("Write", file_path="harness/x.py")
    r = subprocess.run([sys.executable, "-m", "harness.hooks", "PreToolUse"], input=json.dumps(e),
                       capture_output=True, text=True, env={"CLAUDE_PROJECT_DIR": str(root), "PATH": "/usr/bin:/bin"})
    out = json.loads(r.stdout)["hookSpecificOutput"]
    assert out["permissionDecision"] == "deny" and "engine/" in out["permissionDecisionReason"]
    trace = [json.loads(line) for line in (root / "runs" / "sess.jsonl").read_text().splitlines()]
    assert trace[-1]["kind"] == "policy" and trace[-1]["decision"] == "deny" and trace[-1]["agent_type"] == "storage-agent"


def test_post_tool_use_trace_bez_sadrzaja_datoteke(root):
    e = ev("Write", file_path="engine/A.java", content="x" * 5000)
    e.update(tool_response={"success": True}, duration_ms=12)
    hooks.handle("PostToolUse", e)
    rec = json.loads((root / "runs" / "sess.jsonl").read_text().splitlines()[-1])
    assert rec["kind"] == "tool" and rec["ok"] and rec["input"]["content_chars"] == 5000 and "content" not in rec["input"]


def test_subagent_stop_racuna_trosak_iz_transkripta(root, tmp_path):
    w = Workflow(root, gate=FakeGate([True]))
    w.plan_save(phases(), [step("S-001")], "plan", "claude-opus-5-5")
    (root / "engine" / "S-001.txt").touch()
    w.step_start("S-001")
    tr = tmp_path / "agent.jsonl"
    msg = {"type": "assistant", "message": {"id": "m1", "role": "assistant", "model": "claude-sonnet-5-5",
                                            "usage": {"input_tokens": 1_000_000, "output_tokens": 100_000}}}
    tr.write_text("\n".join([json.dumps(msg), json.dumps(msg), "smeće"]))     # isti id se broji jednom
    e = {"session_id": "sess", "agent_id": "a1", "agent_type": "build-agent", "agent_transcript_path": str(tr)}
    hooks.handle("SubagentStop", e)
    rec = json.loads((root / "runs" / "sess.jsonl").read_text().splitlines()[-1])
    assert rec["kind"] == "subagent.stop" and rec["step_id"] == "S-001" and rec["attempt"] == 1
    assert rec["cost_usd"] == pytest.approx(3.0) and rec["turns"] == 1
    assert w.step_finish("S-001", "ok", [])["cost_usd"] == pytest.approx(3.0)   # step_finish ga uračuna


@pytest.mark.parametrize("cmd,writes", [
    ("echo x >> LOG.md", True),
    ("echo x > state/state.json", True),
    ("sed -i '' s/a/b/ engine/A.java", True),
    ("cp /tmp/A.java engine/src/A.java", True),
    ("rm -rf state/checkpoints", True),
    ("cd engine && touch Foo.java", False),                   # cd u engine pa relativni put: heuristika ga ne vidi
    ("grep -n x PLAN.md LOG.md | head", False),
    ("python3 -c \"import re; re.sub(r'<[^>]+>', '', open('PLAN.md').read())\"", False),
    ("cat <<'X' > /tmp/p.py\nopen('LOG.md','a').write('x')\nX", False),   # tijelo heredoca nije cilj
    ("ls state/ 2>&1 | head", False),
    ("cat LOG.md > /tmp/kopija.md", False),
])
def test_heuristika_ljuske(cmd, writes):
    assert hooks.bash_writes_protected(cmd) is writes


def test_interni_alati_i_glob_uzorak(root):
    assert decision(ev("SubagentHandback", result="DONE")) == "allow"
    assert decision(ev("Glob", pattern="engine/**/*.java")) == "allow"
    assert decision(ev("Glob", pattern="**/*.py")) == "deny"
    assert decision(ev("Glob", pattern="*.java", path=".")) == "deny"


def test_prazni_interni_subagent_stop_se_ne_biljezi(root):
    hooks.handle("SubagentStop", {"session_id": "sess", "agent_id": "x", "agent_type": ""})
    assert not (root / "runs" / "sess.jsonl").exists()
