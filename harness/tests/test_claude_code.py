"""Claude Code backend bez mreže: lažni `claude` program glumi CLI.

U načinu 'agent' lažni CLI stvarno pokrene naš MCP server agenta (iz --mcp-config) i preko njega
pozove alate, pa se provjerava cijeli put: MCP → Toolbox → policy → datoteka → signal → trace.
"""

import json
import os
import stat
import sys
import textwrap

import pytest

from harness.claude_code import AGENT_TOOLS, ClaudeCodeBackend, ClaudeCodeStepAgent, run_claude
from harness.errors import FatalError, RetriableError
from harness.trace import Tracer
from conftest import make_step

FAKE = textwrap.dedent(f"""\
    #!{sys.executable}
    import json, os, sys, time
    args = sys.argv[1:]
    prompt = sys.stdin.read()
    rec = {{"args": args, "prompt": prompt, "cwd": os.getcwd(),
           "has_key": "ANTHROPIC_API_KEY" in os.environ}}
    open(os.environ["FAKE_CC_LOG"], "w").write(json.dumps(rec))
    mode = os.environ.get("FAKE_CC_MODE", "ok")
    ok = {{"type": "result", "subtype": "success", "is_error": False, "result": "gotovo", "num_turns": 3,
          "session_id": "s1", "total_cost_usd": 0.12,
          "usage": {{"input_tokens": 100, "output_tokens": 50, "cache_read_input_tokens": 10,
                    "cache_creation_input_tokens": 5}},
          "modelUsage": {{"claude-sonnet-5-5": {{"outputTokens": 50}}}}, "permission_denials": []}}
    if mode == "auth":
        print(json.dumps({{**ok, "is_error": True, "subtype": "success", "total_cost_usd": 0,
                          "result": "Failed to authenticate: OAuth session expired and could not be refreshed"}}))
    elif mode == "garbage":
        print("nešto nije JSON"); sys.exit(1)
    elif mode == "sleep":
        time.sleep(5)
    elif mode == "budget":
        print(json.dumps({{**ok, "is_error": True, "subtype": "error_max_budget_usd", "result": ""}}))
    elif mode == "planner":
        print(json.dumps({{**ok, "structured_output": {{"steps": [], "notes": "n"}}}}))
    elif mode == "agent":
        import anyio, mcp
        from mcp import StdioServerParameters
        cfg = json.load(open(args[args.index("--mcp-config") + 1]))["mcpServers"]["lusql-agent"]
        server = StdioServerParameters(command=cfg["command"], args=cfg["args"], env={{**os.environ, **cfg["env"]}})
        calls = json.loads(os.environ["FAKE_CC_CALLS"])
        out = []
        async def go():
            async with mcp.Client(server) as c:
                for name, a in calls:
                    r = await c.call_tool(name, a)
                    out.append(r.structured_content)
        anyio.run(go)
        open(os.environ["FAKE_CC_LOG"] + ".tools", "w").write(json.dumps(out))
        print(json.dumps(ok))
    else:
        print(json.dumps(ok))
""")


@pytest.fixture
def cc(tmp_path, monkeypatch):
    root = tmp_path / "proj"
    (root / "engine").mkdir(parents=True)
    (root / "runs").mkdir()
    exe = tmp_path / "claude"
    exe.write_text(FAKE)
    exe.chmod(exe.stat().st_mode | stat.S_IEXEC)
    log = tmp_path / "cc.json"
    monkeypatch.setenv("LUSQL_CLAUDE_BIN", str(exe))
    monkeypatch.setenv("FAKE_CC_LOG", str(log))
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-ne-smije-proci")
    monkeypatch.setenv("PYTHONPATH", os.pathsep.join(sys.path))

    def seen():
        return json.loads(log.read_text())

    def tools_out():
        return json.loads((tmp_path / "cc.json.tools").read_text())
    return root, seen, tools_out, monkeypatch


def flag(args, name):
    return args[args.index(name) + 1]


def test_izolirani_poziv_bez_ugradjenih_alata_i_bez_kljuca(cc, tmp_path):
    root, seen, _, _ = cc
    tr = Tracer(root / "runs", run_id="r")
    run = run_claude("bok", model="claude-haiku-5-5", system="sys", tracer=tr, purpose="test")
    s = seen()
    assert flag(s["args"], "--tools") == "" and "--strict-mcp-config" in s["args"] and "--restricted" in s["args"]
    assert flag(s["args"], "--system-prompt") == "sys" and flag(s["args"], "--model") == "claude-haiku-5-5"
    assert "--no-session-persistence" in s["args"] and "--disable-slash-commands" in s["args"]
    assert s["prompt"] == "bok" and s["has_key"] is False          # prompt preko stdina, ključ maknut
    assert not s["cwd"].startswith(str(root))                     # privremena mapa: bez CLAUDE.md/memorije
    assert run.cost_usd == pytest.approx(0.12) and run.input_tokens == 100 and run.num_turns == 3
    ev = [e for e in tr.read() if e["kind"] == "llm_call"][0]
    assert ev["backend"] == "claude-code" and ev["ok"] and ev["cost_notional"] and ev["purpose"] == "test"


def test_istekla_prijava_je_fatalna_s_uputom(cc, tmp_path):
    root, _, _, mp = cc
    mp.setenv("FAKE_CC_MODE", "auth")
    tr = Tracer(root / "runs", run_id="r")
    with pytest.raises(FatalError, match="/login"):
        run_claude("x", model="claude-haiku-5-5", system="s", tracer=tr)
    assert [e for e in tr.read() if e["kind"] == "llm_call"][0]["ok"] is False


@pytest.mark.parametrize("mode,exc", [("garbage", RetriableError), ("sleep", RetriableError)])
def test_pokvaren_izlaz_i_timeout_su_prolazni(cc, mode, exc):
    _, _, _, mp = cc
    mp.setenv("FAKE_CC_MODE", mode)
    with pytest.raises(exc):
        run_claude("x", model="claude-haiku-5-5", system="s", timeout_s=1)


def test_nema_cli_ja_je_fatalno(cc, tmp_path):
    _, _, _, mp = cc
    mp.setenv("LUSQL_CLAUDE_BIN", str(tmp_path / "nema"))
    with pytest.raises(FatalError, match="LUSQL_CLAUDE_BIN"):
        run_claude("x", model="claude-haiku-5-5", system="s")


def test_planer_dobiva_strukturirani_izlaz(cc):
    _, seen, _, mp = cc
    mp.setenv("FAKE_CC_MODE", "planner")
    r = ClaudeCodeBackend().create(model="claude-opus-5-5", system="plan", output_schema={"type": "object"},
                                   messages=[{"role": "user", "content": "napravi plan"}])
    assert json.loads(r.text()) == {"steps": [], "notes": "n"}
    assert json.loads(flag(seen()["args"], "--json-schema")) == {"type": "object"}
    assert r.model == "claude-sonnet-5-5" and r.requested_model == "claude-opus-5-5"


def test_planer_ne_prima_vlastite_alate(cc):
    with pytest.raises(FatalError):
        ClaudeCodeBackend().create(model="m", system="s", messages=[], tools=[{"name": "t"}])


def test_ispravak_plana_spljosti_povijest(cc):
    _, seen, _, _ = cc
    ClaudeCodeBackend().create(model="claude-opus-5-5", system="s", messages=[
        {"role": "user", "content": "plan"}, {"role": "assistant", "content": [{"type": "text", "text": "{}"}]},
        {"role": "user", "content": "popravi"}])
    p = seen()["prompt"]
    assert "plan" in p and "TVOJ PRETHODNI ODGOVOR" in p and p.rstrip().endswith("popravi")


def agent_run(cc, calls, mode="agent"):
    root, seen, tools_out, mp = cc
    mp.setenv("FAKE_CC_MODE", mode)
    mp.setenv("FAKE_CC_CALLS", json.dumps(calls))
    tr = Tracer(root / "runs", run_id="r")
    agent = ClaudeCodeStepAgent(root, tracer=tr, max_budget_usd=2.0)
    with tr.span("attempt", step_id="S-001") as sp:
        try:
            out = agent.execute(make_step("S-001"), "claude-sonnet-5-5", None)
        finally:
            parent = tr.read()[0]["span_id"]
    return root, seen, tr, out, parent


def test_agent_pise_preko_mcp_i_zatvara_korak(cc):
    root, seen, tr, out, parent = agent_run(cc, [
        ["write_file", {"path": "engine/A.java", "content": "class A {}"}],
        ["finish", {"summary": "napisano"}],
    ])
    assert (root / "engine" / "A.java").read_text() == "class A {}"
    assert out.summary == "napisano" and out.files_changed == ["engine/A.java"]
    assert out.cost_usd == pytest.approx(0.12) and out.usage.input_tokens == 115
    args = seen()["args"]
    assert flag(args, "--allowedTools").split(",") == AGENT_TOOLS
    assert flag(args, "--max-budget-usd") == "2.00"
    events = tr.read()
    tool_ev = [e for e in events if e["kind"] == "tool"]
    assert tool_ev and all(e["parent_id"] == parent for e in tool_ev)   # MCP proces piše pod span pokušaja
    assert any(e["kind"] == "agent.finish" for e in events)


def test_policy_vrijedi_i_preko_mcp(cc):
    root, _, _, out, _ = agent_run(cc, [
        ["write_file", {"path": "harness/zlo.py", "content": "x"}],
        ["read_file", {"path": ".env"}],
        ["finish", {"summary": "ok"}],
    ])
    _, _, tools_out, _ = cc
    res = tools_out()
    assert res[0]["ok"] is False and res[0]["error"]["class"] == "policy_denied"
    assert res[1]["ok"] is False
    assert not (root / "harness" / "zlo.py").exists() and out.files_changed == []


def test_prepisivanje_testa_bez_covjeka_je_odbijeno(cc):
    root, _, _, mp = cc
    t = root / "engine" / "src" / "test" / "java" / "XTest.java"
    t.parent.mkdir(parents=True)
    t.write_text("original")
    agent_run(cc, [["write_file", {"path": "engine/src/test/java/XTest.java", "content": "oslabljen"}],
                   ["finish", {"summary": "ok"}]])
    assert t.read_text() == "original"


def test_blokada_je_fatalna(cc):
    with pytest.raises(FatalError, match="sučelje"):
        agent_run(cc, [["report_blocked", {"reason": "sučelje nejasno", "missing": "tip"}]])


def test_bez_finish_je_prolazno_i_nosi_trosak(cc):
    with pytest.raises(RetriableError) as e:
        agent_run(cc, [["list_dir", {"path": "engine"}]])
    assert e.value.cost_usd == pytest.approx(0.12)


def test_probijen_budzet_je_prolazan(cc):
    with pytest.raises(RetriableError, match="error_max_budget_usd"):
        agent_run(cc, [], mode="budget")
