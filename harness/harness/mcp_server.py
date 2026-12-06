"""Uski MCP server harnessa (stdio): izlaže green gate i stanje gradnje kao MCP alate.

Granice povjerenja:
- nema alata za proizvoljne naredbe ni za pisanje datoteka; jedina naredba je Gradle s bijele liste gatea;
- alati za čitanje vraćaju samo stanje harnessa (status, plan koraka, kraj LOG-a), ne proizvoljne datoteke;
- ulazi se validiraju (enum naredbe, uzorak filtra/ID-a, granice broja redaka).

Koriste ga: harness sam (McpGate, kao MCP klijent) i Claude Code (preko .mcp.json u korijenu projekta).
Pokretanje: python -m harness.mcp_server   (korijen projekta: varijabla LUSQL_ROOT ili zadano AIAA/)
"""

from __future__ import annotations

import json
import os
import re
from pathlib import Path
from typing import Any, Literal

from mcp.server.mcpserver import MCPServer
from mcp.types import ToolAnnotations

from .gate import Gate, GateCommandNotAllowed
from .state import StateStore

ROOT = Path(os.environ.get("LUSQL_ROOT", Path(__file__).resolve().parents[2]))
STEP_ID = re.compile(r"^S-\d{3}$")

server = MCPServer(
    name="lusql-harness",
    instructions="Green gate i stanje gradnje lusql enginea. Samo Gradle s bijele liste; bez pisanja datoteka.",
)

READ_ONLY = ToolAnnotations(read_only_hint=True, destructive_hint=False, idempotent_hint=True, open_world_hint=False)
GATE = ToolAnnotations(read_only_hint=False, destructive_hint=False, idempotent_hint=True, open_world_hint=False)


def _gate() -> Gate:
    return Gate(ROOT / "engine", timeout_s=float(os.environ.get("LUSQL_GATE_TIMEOUT", "600")))


@server.tool(description="Pokreni Gradle u engine/: 'test' (uz opcionalni filtar, npr. *TypeTest) ili 'build'. "
                         "Vraća prošao/pao, kod izlaza i kraj izlaza.", annotations=GATE, structured_output=True)
def run_gradle(command: Literal["test", "build"], test_filter: str = "") -> dict[str, Any]:
    args = ["--tests", test_filter] if test_filter else []
    if test_filter and command != "test":
        return {"ok": False, "error": "test_filter je dopušten samo uz 'test'"}
    try:
        r = _gate().run(command, args)
    except GateCommandNotAllowed as e:
        return {"ok": False, "error": str(e)}
    return {"ok": True, "passed": r.passed, "returncode": r.returncode, "timed_out": r.timed_out,
            "duration_s": r.duration_s, "output_tail": r.output_tail}


@server.tool(description="Stanje harnessa: faza, status faze, koraci i ukupni trošak.", annotations=READ_ONLY,
             structured_output=True)
def harness_status() -> dict[str, Any]:
    s = StateStore(ROOT / "state").load()
    return {"phase": s.phase, "phase_status": s.phase_status, "version": s.version,
            "total_cost_usd": s.total_cost_usd,
            "steps": {k: {"status": v.status, "attempts": v.attempts, "model": v.model} for k, v in s.steps.items()}}


@server.tool(description="Ugovor jednog koraka iz odobrenog plana (npr. S-101).", annotations=READ_ONLY,
             structured_output=True)
def plan_step(step_id: str) -> dict[str, Any]:
    if not STEP_ID.match(step_id):
        return {"ok": False, "error": "step_id mora biti oblika S-NNN"}
    p = ROOT / "state" / "plan.json"
    if not p.exists():
        return {"ok": False, "error": "plan još ne postoji"}
    for s in json.loads(p.read_text(encoding="utf-8"))["steps"]:
        if s["id"] == step_id:
            return {"ok": True, "step": s}
    return {"ok": False, "error": f"nema koraka {step_id}"}


@server.tool(description="Zadnjih N redaka LOG.md (1–200).", annotations=READ_ONLY)
def log_tail(lines: int = 40) -> str:
    p = ROOT / "LOG.md"
    if not p.exists():
        return ""
    n = max(1, min(int(lines), 200))
    return "\n".join(p.read_text(encoding="utf-8").splitlines()[-n:])


def main() -> None:
    server.run("stdio")


if __name__ == "__main__":
    main()
