"""Gate preko MCP-a: harness kao MCP klijent poziva vlastiti MCP server (run_gradle).

Rezultat MCP servera smatra se nepouzdanim: strogo se provjerava oblik (tipovi polja, ograničena duljina
izlaza). Sve što nije ispravno — greška alata, timeout, neočekivan oblik, pokvaren proces — tretira se
kao CRVEN gate, nikad kao zelen. Tako ni pokvaren ni zlonamjeran server ne može "progurati" korak.
"""

from __future__ import annotations

import os
import sys
from pathlib import Path
from typing import Any

import anyio
import mcp
from mcp import StdioServerParameters

from .gate import DEFAULT_COMMANDS, GateCommandNotAllowed, GateResult

MAX_TAIL = 8000


def parse_gate_result(name: str, payload: Any) -> GateResult:
    """Validacija nepouzdanog rezultata MCP alata run_gradle."""
    def bad(why: str) -> GateResult:
        return GateResult(name, False, None, 0.0, f"[mcp] neispravan rezultat servera: {why}")

    if not isinstance(payload, dict):
        return bad(f"očekivan objekt, dobiven {type(payload).__name__}")
    if payload.get("ok") is not True:
        return bad(str(payload.get("error", "ok != true"))[:500])
    passed, rc, to = payload.get("passed"), payload.get("returncode"), payload.get("timed_out")
    dur, tail = payload.get("duration_s"), payload.get("output_tail")
    if not isinstance(passed, bool) or not isinstance(to, bool):
        return bad("passed/timed_out nisu bool")
    if rc is not None and (not isinstance(rc, int) or isinstance(rc, bool)):
        return bad("returncode nije int")
    if not isinstance(dur, (int, float)) or not isinstance(tail, str):
        return bad("duration_s/output_tail krivog tipa")
    if passed and (rc != 0 or to):                      # nekonzistentno: "prošao" a kod != 0
        return bad("passed=true uz returncode != 0 ili timeout")
    return GateResult(name, passed, rc, float(dur), tail[-MAX_TAIL:], timed_out=to)


class McpGate:
    def __init__(self, root: Path, timeout_s: float = 900.0, server: Any = None) -> None:
        self.root = Path(root)
        self.timeout_s = timeout_s
        # server: in-process MCPServer (testovi) ili None → stdio podproces `python -m harness.mcp_server`
        self.server = server or StdioServerParameters(
            command=sys.executable, args=["-m", "harness.mcp_server"],
            env={**os.environ, "LUSQL_ROOT": str(self.root)})

    def run(self, name: str, extra_args: list[str] | None = None) -> GateResult:
        if name not in ("test", "build") or name not in DEFAULT_COMMANDS:
            raise GateCommandNotAllowed(f"naredba '{name}' nije dostupna preko MCP gatea")
        extra = list(extra_args or [])
        test_filter = extra[1] if extra[:1] == ["--tests"] and len(extra) == 2 else ""
        if extra and not test_filter:
            raise GateCommandNotAllowed(f"MCP gate podržava samo --tests <filtar>, ne {extra}")
        try:
            return anyio.run(self._call, name, test_filter)
        except TimeoutError:
            return GateResult(name, False, None, self.timeout_s, "[mcp] timeout poziva", timed_out=True)
        except Exception as e:  # noqa: BLE001 — pad servera/transporta = crven gate
            return GateResult(name, False, None, 0.0, f"[mcp] greška transporta: {type(e).__name__}: {e}")

    async def _call(self, name: str, test_filter: str) -> GateResult:
        args = {"command": name, **({"test_filter": test_filter} if test_filter else {})}
        with anyio.fail_after(self.timeout_s):
            async with mcp.Client(self.server, read_timeout_seconds=self.timeout_s) as client:
                result = await client.call_tool("run_gradle", args)
        if getattr(result, "is_error", False):
            return parse_gate_result(name, {"ok": False, "error": _text(result)})
        payload = getattr(result, "structured_content", None)
        if isinstance(payload, dict) and set(payload) == {"result"}:      # omotani povratni tip
            payload = payload["result"]
        return parse_gate_result(name, payload)


def _text(result: Any) -> str:
    return " ".join(getattr(c, "text", "") for c in getattr(result, "content", []) or [])[:500]
