"""Backend preko Claude Codea u headless načinu (`claude -p`) — besplatna alternativa API ključu.

Koristi pretplatu prijavljenog korisnika Claude Codea, pa ne treba ANTHROPIC_API_KEY. Kontroler,
gate, LOG, state i trace ostaju isti; mijenja se samo tko vrti petlju model → alat:

- sub-agent: Claude Code vrti petlju sam, ali s ISKLJUČENIM svim ugrađenim alatima (--tools "")
  i samo našim MCP serverom `lusql-agent` (--strict-mcp-config). Alati su isti Toolbox kao kod
  API backenda (iste sheme, isti policy, isti trace). Je li korak zatvoren (finish/report_blocked)
  orkestrator čita iz signalne datoteke koju piše MCP server — ne iz teksta modela.
- planer: jedan poziv bez alata, sa strukturiranim izlazom (--json-schema).

Izolacija od korisnikovog okruženja: radni direktorij je privremena mapa (nema CLAUDE.md ni
auto-memorije projekta), --restricted (ne čita user/project/local postavke ni hookove),
--system-prompt (zamjenjuje zadani prompt), --disable-slash-commands, --no-session-persistence.
Iz okoline se mičemo ANTHROPIC_API_KEY/ANTHROPIC_AUTH_TOKEN da poziv sigurno ide na pretplatu.

Cijena koju CLI vraća (total_cost_usd) je ekvivalent API cijene — pretplata se ne naplaćuje po
pozivu, ali je bilježimo i brojimo u budžet da limiti i evaluacije ostanu usporedivi.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass, field
from pathlib import Path
from types import SimpleNamespace
from typing import Any

from .controller import AgentOutcome, Step, Usage
from .errors import FatalError, RetriableError
from .llm import LlmResponse
from .prompts import SUB_AGENT_SYSTEM, step_user_message
from .tools import SCHEMAS

SERVER_NAME = "lusql-agent"
AGENT_TOOLS = [f"mcp__{SERVER_NAME}__{n}" for n in SCHEMAS]
STRIP_ENV = ("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "CLAUDECODE", "CLAUDE_CODE_ENTRYPOINT")
AUTH_HINT = ("Claude Code nije prijavljen ili je prijava istekla. U SVOM terminalu pokreni `claude`, "
             "upiši /login i prijavi se, pa ponovi naredbu. (Ništa ne lijepi u chat.)")
AGENT_SUFFIX = (
    "\n\nAlati su ti dostupni preko MCP servera 'lusql-agent' (npr. mcp__lusql-agent__write_file). "
    "Nemaš ljusku ni druge alate. Korak zatvaraš ISKLJUČIVO alatom finish ili report_blocked."
)


def claude_bin() -> str:
    return os.environ.get("LUSQL_CLAUDE_BIN", "claude")


@dataclass
class ClaudeRun:
    """Sažetak jednog `claude -p` poziva (iz --output-format json)."""
    result: str
    is_error: bool
    subtype: str
    model: str
    cost_usd: float = 0.0
    input_tokens: int = 0
    output_tokens: int = 0
    cache_read_tokens: int = 0
    cache_write_tokens: int = 0
    num_turns: int = 0
    session_id: str | None = None
    duration_s: float = 0.0
    structured: Any = None
    raw: dict = field(default_factory=dict)


def _actual_model(data: dict, requested: str) -> str:
    usage = data.get("modelUsage") or {}
    if isinstance(usage, dict) and usage:
        # model s najviše izlaznih tokena je onaj koji je radio posao
        return max(usage, key=lambda m: (usage[m] or {}).get("outputTokens", 0))
    return requested


def _classify(text: str) -> type[Exception]:
    low = text.lower()
    if any(w in low for w in ("authenticate", "oauth", "/login", "not logged in", "invalid api key")):
        return FatalError
    if any(w in low for w in ("usage limit", "limit reached", "credit balance")):
        return FatalError
    return RetriableError


def _env() -> dict[str, str]:
    return {k: v for k, v in os.environ.items() if k not in STRIP_ENV}


def run_claude(prompt: str, *, model: str, system: str, tracer=None, timeout_s: float = 900,
               mcp_config: Path | None = None, allowed_tools: list[str] | None = None,
               json_schema: dict | None = None, max_budget_usd: float | None = None,
               purpose: str = "agent") -> ClaudeRun:
    with tempfile.TemporaryDirectory(prefix="lusql-cc-") as work:
        cmd = [claude_bin(), "-p", "--model", model, "--output-format", "json",
               "--system-prompt", system, "--tools", "", "--restricted", "--strict-mcp-config",
               "--disable-slash-commands", "--no-session-persistence"]
        if mcp_config is not None:
            cmd += ["--mcp-config", str(mcp_config)]
        if allowed_tools:
            cmd += ["--allowedTools", ",".join(allowed_tools)]
        if json_schema is not None:
            cmd += ["--json-schema", json.dumps(json_schema)]
        if max_budget_usd is not None:
            cmd += ["--max-budget-usd", f"{max_budget_usd:.2f}"]

        t0 = time.monotonic()

        def fail(cls, msg):
            if tracer is not None:
                tracer.event("llm_call", backend="claude-code", purpose=purpose, requested_model=model, ok=False,
                             error_class="fatal" if cls is FatalError else "retriable", error=msg[:500],
                             latency_s=round(time.monotonic() - t0, 3))
            return cls(msg)

        try:
            # prompt ide preko stdina (nema ograničenja duljine argumenta, nema čekanja na stdin)
            proc = subprocess.run(cmd, input=prompt, capture_output=True, text=True, cwd=work,
                                  env=_env(), timeout=timeout_s)
        except FileNotFoundError:
            raise fail(FatalError, f"nema Claude Code CLI-ja ('{claude_bin()}'); instaliraj ga ili postavi LUSQL_CLAUDE_BIN")
        except subprocess.TimeoutExpired:
            raise fail(RetriableError, f"claude -p nije završio u {timeout_s:.0f} s")

        try:
            data = json.loads(proc.stdout)
            if not isinstance(data, dict):
                raise ValueError("izlaz nije JSON objekt")
        except ValueError:
            tail = (proc.stderr or proc.stdout or "")[-1500:]
            raise fail(_classify(tail), f"claude -p (izlaz {proc.returncode}) nije vratio JSON: {tail}")

    u = data.get("usage") or {}
    run = ClaudeRun(
        result=str(data.get("result") or ""), is_error=bool(data.get("is_error")),
        subtype=str(data.get("subtype") or ""), model=_actual_model(data, model),
        cost_usd=float(data.get("total_cost_usd") or 0.0),
        input_tokens=int(u.get("input_tokens") or 0), output_tokens=int(u.get("output_tokens") or 0),
        cache_read_tokens=int(u.get("cache_read_input_tokens") or 0),
        cache_write_tokens=int(u.get("cache_creation_input_tokens") or 0),
        num_turns=int(data.get("num_turns") or 0), session_id=data.get("session_id"),
        duration_s=round(time.monotonic() - t0, 3), structured=data.get("structured_output"), raw=data,
    )
    if tracer is not None:
        tracer.event("llm_call", backend="claude-code", purpose=purpose, ok=not run.is_error,
                     requested_model=model, model=run.model, fallback=run.model != model, subtype=run.subtype,
                     input_tokens=run.input_tokens, output_tokens=run.output_tokens,
                     cache_read_tokens=run.cache_read_tokens, cache_write_tokens=run.cache_write_tokens,
                     cost_usd=round(run.cost_usd, 6), cost_notional=True, num_turns=run.num_turns,
                     latency_s=run.duration_s, session_id=run.session_id,
                     permission_denials=len(data.get("permission_denials") or []),
                     error=run.result[:500] if run.is_error else None)
    if run.is_error and _classify(run.result) is FatalError:
        e = FatalError(f"{AUTH_HINT if 'auth' in run.result.lower() or 'login' in run.result.lower() else ''} "
                       f"[claude -p: {run.result[:300]}]".strip())
        e.cost_usd = run.cost_usd
        raise e
    return run


class ClaudeCodeStepAgent:
    """Jedan execute() = jedan `claude -p` proces + jedan MCP server s alatima za taj pokušaj."""

    def __init__(self, root: Path, *, tracer=None, max_budget_usd: float = 3.0) -> None:
        self.root = Path(root).resolve()
        self.tracer = tracer
        self.max_budget_usd = max_budget_usd

    def execute(self, step: Step, model: str, feedback: str | None) -> AgentOutcome:
        with tempfile.TemporaryDirectory(prefix="lusql-agent-") as tmp:
            signal_file = Path(tmp) / "signal.json"
            config = Path(tmp) / "mcp.json"
            env = {"LUSQL_ROOT": str(self.root), "LUSQL_SIGNAL_FILE": str(signal_file)}
            if self.tracer is not None:
                env["LUSQL_RUN_ID"] = self.tracer.run_id
                if self.tracer.current_span:
                    env["LUSQL_PARENT_SPAN"] = self.tracer.current_span
            config.write_text(json.dumps({"mcpServers": {SERVER_NAME: {
                "command": sys.executable, "args": ["-m", "harness.agent_mcp"], "env": env}}}))

            try:
                run = run_claude(step_user_message(step, feedback), model=model,
                                 system=SUB_AGENT_SYSTEM + AGENT_SUFFIX, tracer=self.tracer,
                                 timeout_s=step.max_minutes * 60, mcp_config=config, allowed_tools=AGENT_TOOLS,
                                 max_budget_usd=self.max_budget_usd, purpose=f"step:{step.id}")
            except (FatalError, RetriableError) as e:
                e.cost_usd = getattr(e, "cost_usd", 0.0)
                raise
            sig = json.loads(signal_file.read_text()) if signal_file.exists() else {}

        usage = Usage(input_tokens=run.input_tokens + run.cache_read_tokens + run.cache_write_tokens,
                      output_tokens=run.output_tokens)
        files = list(sig.get("files_written") or [])

        def fail(cls, msg):
            e = cls(msg)
            e.cost_usd = run.cost_usd
            return e

        if sig.get("signal") == "finish":
            if self.tracer is not None:
                self.tracer.event("agent.finish", step_id=step.id, turns=run.num_turns, files=files)
            return AgentOutcome(summary=sig.get("message", ""), files_changed=files, usage=usage,
                                cost_usd=run.cost_usd)
        if sig.get("signal") == "blocked":
            raise fail(FatalError, f"agent je prijavio blokadu: {sig.get('message', '')}")
        if run.is_error:
            raise fail(RetriableError, f"claude -p je stao ({run.subtype}): {run.result[:300]}")
        raise fail(RetriableError, "agent je završio bez finish/report_blocked — korak nije zatvoren")


class ClaudeCodeBackend:
    """LlmBackend za planera: jedan poziv bez alata. Poruke se spljošte u jedan prompt."""

    def __init__(self, tracer=None, timeout_s: float = 900) -> None:
        self.tracer = tracer
        self.timeout_s = timeout_s

    @staticmethod
    def _flatten(messages: list[dict]) -> str:
        parts = []
        for m in messages:
            c = m["content"]
            if not isinstance(c, str):
                c = "".join(getattr(b, "text", "") if not isinstance(b, dict) else b.get("text", "") for b in c)
            label = "KORISNIK" if m["role"] == "user" else "TVOJ PRETHODNI ODGOVOR"
            parts.append(c if len(messages) == 1 else f"=== {label} ===\n{c}")
        return "\n\n".join(parts)

    def create(self, *, model, system, messages, tools=None, effort=None, output_schema=None, max_tokens=16000):
        if tools:
            raise FatalError("ClaudeCodeBackend ne podržava vlastite alate — za korake koristi ClaudeCodeStepAgent")
        run = run_claude(self._flatten(messages), model=model, system=system, tracer=self.tracer,
                         timeout_s=self.timeout_s, json_schema=output_schema, purpose="planner")
        if run.is_error:
            raise RetriableError(f"claude -p je stao ({run.subtype}): {run.result[:300]}")
        text = json.dumps(run.structured, ensure_ascii=False) if run.structured is not None else run.result
        return LlmResponse(content=[SimpleNamespace(type="text", text=text)], stop_reason="end_turn",
                           model=run.model, requested_model=model, input_tokens=run.input_tokens,
                           output_tokens=run.output_tokens, cache_read_tokens=run.cache_read_tokens,
                           cache_write_tokens=run.cache_write_tokens, cost_usd=run.cost_usd,
                           cost_estimated=True, request_id=run.session_id, latency_s=run.duration_s)
