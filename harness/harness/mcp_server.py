"""Uski MCP server harnessa (stdio): izlaže green gate i stanje gradnje kao MCP alate.

Granice povjerenja:
- nema alata za proizvoljne naredbe ni za pisanje koda; jedina naredba je Gradle s bijele liste gatea;
- stanje (state/), PLAN.md i LOG.md mijenjaju se SAMO alatima tijeka koraka (workflow.py), nikad izravno;
- alati koji traže čovjeka (step_retry, plan_save, phase_complete) u .claude/settings.json su na "ask";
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
from .logbook import LogTamperedError
from .state import StaleStateError, StateStore
from .workflow import Workflow, WorkflowError

ROOT = Path(os.environ.get("LUSQL_ROOT", Path(__file__).resolve().parents[2]))
STEP_ID = re.compile(r"^S-\d{3,4}$")

server = MCPServer(
    name="lusql-harness",
    instructions="Harness gradnje lusql enginea: green gate, tijek koraka (step_start → sub-agent → step_finish), "
                 "LOG.md i plan. Stanje i LOG mijenjaju se samo ovim alatima.",
)

READ_ONLY = ToolAnnotations(read_only_hint=True, destructive_hint=False, idempotent_hint=True, open_world_hint=False)
GATE = ToolAnnotations(read_only_hint=False, destructive_hint=False, idempotent_hint=True, open_world_hint=False)
STATE = ToolAnnotations(read_only_hint=False, destructive_hint=False, idempotent_hint=False, open_world_hint=False)


def _gate() -> Gate:
    return Gate(ROOT / "engine", timeout_s=float(os.environ.get("LUSQL_GATE_TIMEOUT", "600")))


@server.tool(description="Pokreni Gradle u engine/: 'test' (uz opcionalni filtar, npr. *TypeTest), 'build' ili "
                         "jednokratno 'wrapper' (generira ./gradlew). Vraća prošao/pao, kod izlaza i kraj izlaza.",
             annotations=GATE, structured_output=True)
def run_gradle(command: Literal["test", "build", "wrapper"], test_filter: str = "") -> dict[str, Any]:
    args = ["--tests", test_filter] if test_filter else []
    if test_filter and command != "test":
        return {"ok": False, "error": "test_filter je dopušten samo uz 'test'"}
    try:
        r = _gate().run(command, args)
    except GateCommandNotAllowed as e:
        return {"ok": False, "error": str(e)}
    return {"ok": True, "passed": r.passed, "returncode": r.returncode, "timed_out": r.timed_out,
            "failure_kind": r.failure_kind, "retriable": r.retriable,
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
        return {"ok": False, "error": "step_id mora biti oblika S-NNN ili S-NNNN"}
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


def _wf(fn, *args) -> dict[str, Any]:
    try:
        return fn(*args)
    except (WorkflowError, StaleStateError, LogTamperedError) as e:
        return {"ok": False, "error": str(e)}


def _workflow() -> Workflow:
    return Workflow(ROOT, _gate())


def _check_id(step_id: str) -> dict[str, Any] | None:
    return None if STEP_ID.match(step_id) else {"ok": False, "error": "step_id mora biti oblika S-NNN ili S-NNNN"}


@server.tool(description="Započni (ili ponovi) korak: provjerava fazu, ovisnosti i fix budžet, broji pokušaj, bira "
                         "model (eskalacija nakon 2 neuspjeha) i vraća brief za sub-agenta.",
             annotations=STATE, structured_output=True)
def step_start(step_id: str) -> dict[str, Any]:
    return _check_id(step_id) or _wf(_workflow().step_start, step_id)


@server.tool(description="Zatvori pokušaj koraka: harness SAM pokreće green gate (acceptance + svi niži testovi). "
                         "Zeleno → korak gotov i LOG PASS; crveno → LOG FAIL i izlaz za popravak, ili STOP kad je "
                         "budžet potrošen. files = datoteke koje je sub-agent promijenio.",
             annotations=STATE, structured_output=True)
def step_finish(step_id: str, summary: str, files: list[str]) -> dict[str, Any]:
    return _check_id(step_id) or _wf(_workflow().step_finish, step_id, summary, files)


@server.tool(description="Sub-agent je prijavio da je sučelje nejasno ili korak izlazi iz opsega: korak se blokira, "
                         "upis u LOG, stop & report.", annotations=STATE, structured_output=True)
def step_block(step_id: str, reason: str, missing: str) -> dict[str, Any]:
    return _check_id(step_id) or _wf(_workflow().step_block, step_id, reason, missing)


@server.tool(description="Odblokiraj blokirani korak (traži ljudsko odobrenje). reason = zašto se ponavlja i što je promijenjeno.",
             annotations=STATE, structured_output=True)
def step_retry(step_id: str, reason: str) -> dict[str, Any]:
    return _check_id(step_id) or _wf(_workflow().step_retry, step_id, reason)


@server.tool(description="Provjeri prijedlog plana bez spremanja (sheme, ID-ovi, ovisnosti, datoteke pod engine/, "
                         "budžeti). phases je obavezan samo za prvi plan.", annotations=READ_ONLY, structured_output=True)
def plan_validate(steps: list[dict[str, Any]], phases: list[dict[str, Any]] | None = None) -> dict[str, Any]:
    def go():
        ph, st = _workflow().plan_validate(phases, steps)
        return {"ok": True, "phases": len(ph), "steps": len(st)}
    return _wf(go)


@server.tool(description="Spremi plan (traži ljudsko odobrenje): validira, sprema state/plan.json, generira PLAN.md, "
                         "upisuje povijest i LOG. Koraci se dodaju/mijenjaju po id-u; gotovi se ne mijenjaju.",
             annotations=STATE, structured_output=True)
def plan_save(steps: list[dict[str, Any]], change: str, model: str,
              phases: list[dict[str, Any]] | None = None) -> dict[str, Any]:
    return _wf(_workflow().plan_save, phases, steps, change, model)


@server.tool(description="Zatvori aktivnu fazu (traži ljudsko odobrenje): svi koraci moraju biti gotovi i cijeli "
                         "build zelen; zatim se otključava planiranje sljedeće faze.", annotations=STATE,
             structured_output=True)
def phase_complete() -> dict[str, Any]:
    return _wf(_workflow().phase_complete)


@server.tool(description="Upiši odluku, odstupanje ili napomenu u LOG.md (append-only). kind: INFO, ODLUKA ili ODSTUPANJE.",
             annotations=STATE, structured_output=True)
def log_note(title: str, notes: str, kind: Literal["INFO", "ODLUKA", "ODSTUPANJE"] = "INFO") -> dict[str, Any]:
    return _wf(_workflow().log_note, title, notes, kind)


def main() -> None:
    server.run("stdio")


if __name__ == "__main__":
    main()
