from harness.cli import main


def test_init_pa_status(tmp_path, capsys):
    assert main(["--root", str(tmp_path), "status"]) == 1
    assert main(["--root", str(tmp_path), "init"]) == 0
    assert main(["--root", str(tmp_path), "init"]) == 0          # idempotentno
    assert main(["--root", str(tmp_path), "status"]) == 0
    out = capsys.readouterr().out
    assert "već postoji" in out and "verzija stanja : 1" in out


def test_backend_claude_code_je_zadan_i_koristi_cc_agenta(tmp_path, monkeypatch):
    from harness import cli
    from harness.claude_code import ClaudeCodeBackend, ClaudeCodeStepAgent
    monkeypatch.delenv("HARNESS_BACKEND", raising=False)
    orch = cli._orchestrator(tmp_path, 1.0, "direct")
    assert isinstance(orch.backend, ClaudeCodeBackend)
    assert isinstance(orch.make_agent(), ClaudeCodeStepAgent)
    ev = [e for e in orch.tracer.read() if e["kind"] == "run.config"][0]
    assert ev["backend"] == "claude-code"


def test_backend_api_koristi_llm_agenta(tmp_path, monkeypatch):
    from harness import cli
    from harness.agent import LlmStepAgent
    monkeypatch.setenv("ANTHROPIC_API_KEY", "sk-test")
    orch = cli._orchestrator(tmp_path, 1.0, "direct", "api")
    assert isinstance(orch.make_agent(), LlmStepAgent)
