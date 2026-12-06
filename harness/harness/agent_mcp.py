"""MCP server s alatima sub-agenta (za backend preko Claude Codea).

Claude Code se pokreće s isključenim svim ugrađenim alatima (--tools "") i SAMO ovim serverom
(--strict-mcp-config). Svaki alat je tanki omotač oko istog Toolboxa koji koristi i API backend,
pa vrijede iste sheme, ista policy pravila i isti trace. Server živi jedan pokušaj koraka.

Ljudsko odobrenje: server govori MCP protokolom preko stdina/stdouta pa ne može pitati čovjeka u
terminalu. Zato je odobravatelj "uvijek ne" — akcija koja traži odobrenje (npr. prepisivanje
postojećeg testa) se ODBIJA i to se vidi u traceu i u rezultatu alata. Sigurno po zadanom.

Okolina: LUSQL_ROOT, LUSQL_RUN_ID, LUSQL_PARENT_SPAN, LUSQL_SIGNAL_FILE.
"""

from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Any, Literal

from mcp.server.mcpserver import MCPServer

from .gate import Gate
from .policy import PolicyGate, ScriptedApprover
from .tools import SCHEMAS, Toolbox
from .trace import Tracer

ROOT = Path(os.environ.get("LUSQL_ROOT", Path(__file__).resolve().parents[2])).resolve()
SIGNAL_FILE = Path(os.environ.get("LUSQL_SIGNAL_FILE", ROOT / "state" / "agent_signal.json"))

_tracer = Tracer(ROOT / "runs", run_id=os.environ.get("LUSQL_RUN_ID") or None,
                 parent_id=os.environ.get("LUSQL_PARENT_SPAN") or None)
_policy = PolicyGate(ScriptedApprover([]), tracer=_tracer, existing=lambda rel: (ROOT / rel).exists())
toolbox = Toolbox(ROOT, _policy, Gate(ROOT / "engine"), tracer=_tracer)

server = MCPServer(name="lusql-agent",
                   instructions="Alati sub-agenta lusql. Piše se samo pod engine/. Završi s finish ili report_blocked.")


def _record(signal: str | None, message: str = "") -> None:
    """Stanje za orkestrator: koje su datoteke napisane i je li agent zatvorio korak."""
    prev = json.loads(SIGNAL_FILE.read_text()) if SIGNAL_FILE.exists() else {}
    data = {"signal": prev.get("signal") or signal, "message": prev.get("message") or message,
            "files_written": list(toolbox.files_written)}
    if signal and not prev.get("signal"):
        data["signal"], data["message"] = signal, message
    SIGNAL_FILE.parent.mkdir(parents=True, exist_ok=True)
    SIGNAL_FILE.write_text(json.dumps(data, ensure_ascii=False))


def _call(name: str, args: dict) -> dict[str, Any]:
    r = toolbox.call(name, args)
    _record(r.signal, r.message)
    out = json.loads(r.to_content())
    if r.signal:
        out["note"] = "korak zatvoren — ne pozivaj više alate" if r.signal == "finish" else "korak prijavljen kao blokiran"
    return out


def _desc(name: str) -> str:
    return SCHEMAS[name]["description"]


@server.tool(description=_desc("read_file"), structured_output=True)
def read_file(path: str) -> dict[str, Any]:
    return _call("read_file", {"path": path})


@server.tool(description=_desc("list_dir"), structured_output=True)
def list_dir(path: str) -> dict[str, Any]:
    return _call("list_dir", {"path": path})


@server.tool(description=_desc("write_file"), structured_output=True)
def write_file(path: str, content: str) -> dict[str, Any]:
    return _call("write_file", {"path": path, "content": content})


@server.tool(description=_desc("run_gradle"), structured_output=True)
def run_gradle(command: Literal["test", "build", "wrapper"], test_filter: str = "") -> dict[str, Any]:
    args: dict[str, Any] = {"command": command}
    if test_filter:
        args["test_filter"] = test_filter
    return _call("run_gradle", args)


@server.tool(description=_desc("finish"), structured_output=True)
def finish(summary: str) -> dict[str, Any]:
    return _call("finish", {"summary": summary})


@server.tool(description=_desc("report_blocked"), structured_output=True)
def report_blocked(reason: str, missing: str) -> dict[str, Any]:
    return _call("report_blocked", {"reason": reason, "missing": missing})


def main() -> None:
    server.run("stdio")


if __name__ == "__main__":
    main()
