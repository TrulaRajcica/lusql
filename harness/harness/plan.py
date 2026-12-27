"""Plan gradnje: strojni izvor istine je state/plan.json, a PLAN.md se iz njega generira (s kvačicama
iz stanja). Plan predlaže planer-model; harness ga validira i sprema tek nakon ljudskog odobrenja.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path

from . import models
from .controller import Step
from .state import HarnessState
from .tools import ToolInputError, validate

AGENTS = ["parser-agent", "engine-agent", "storage-agent", "test-agent", "ui-agent", "docs-agent", "build-agent"]
TIER_MODELS = [m.model_id for m in models.MODELS.values()]
# Faza je sve prije zadnje dvije znamenke (S-101 → faza 1, S-1001 → faza 10); bez vodećih nula u fazi.
STEP_ID = re.compile(r"^S-(0|[1-9]\d*)(\d{2})$")
SAFE_FILTER = re.compile(r"^[A-Za-z0-9*._]*$")


def _obj(props: dict) -> dict:
    return {"type": "object", "properties": props, "required": list(props), "additionalProperties": False}


_S = {"type": "string"}
_I = {"type": "integer"}
_LIST_S = {"type": "array", "items": _S}
_N = {"type": "number"}
MAX_STEP_COST_USD = 100.0

PHASE_SCHEMA = _obj({"number": _I, "title": _S, "goal": _S, "grade": _S, "done_criteria": _S})
STEP_SCHEMA = _obj({
    "id": _S, "phase": _I, "title": _S, "goal": _S,
    "agent": {"type": "string", "enum": AGENTS},
    "model": {"type": "string", "enum": TIER_MODELS},
    "model_rationale": _S,
    "files": _LIST_S, "interface": _S, "depends_on": _LIST_S, "acceptance": _S,
    "gate_command": {"type": "string", "enum": ["build", "test"]},
    "test_filter": _S,
    "out_of_scope": _S, "max_attempts": _I, "max_minutes": _I,
})
# Opcionalno (G4): gornja granica troška koraka u USD, zbroj svih pokušaja. Bez polja = bez granice,
# pa su stari planovi i dalje valjani.
STEP_SCHEMA["properties"]["max_cost_usd"] = _N
BOOTSTRAP_SCHEMA = _obj({"phases": {"type": "array", "items": PHASE_SCHEMA},
                         "steps": {"type": "array", "items": STEP_SCHEMA},
                         "notes": _S})
PHASE_STEPS_SCHEMA = _obj({"steps": {"type": "array", "items": STEP_SCHEMA}, "notes": _S})


class PlanError(ValueError):
    pass


def check_step(s: dict, known_ids: set[str], phase_numbers: set[int]) -> None:
    """Semantička provjera jednog koraka (shema je već prošla)."""
    m = STEP_ID.match(s["id"])
    if not m:
        raise PlanError(f"{s['id']}: id mora biti oblika S-<faza><dvije znamenke>, npr. S-101 ili S-1001")
    if int(m.group(1)) != s["phase"]:
        raise PlanError(f"{s['id']}: id ne odgovara fazi {s['phase']}")
    if s["phase"] not in phase_numbers:
        raise PlanError(f"{s['id']}: faza {s['phase']} ne postoji u planu")
    if not s["files"]:
        raise PlanError(f"{s['id']}: korak mora navesti datoteke")
    for f in s["files"]:
        if not f.startswith("engine/") or ".." in f.split("/"):
            raise PlanError(f"{s['id']}: datoteka izvan engine/: {f}")
    for d in s["depends_on"]:
        if d not in known_ids:
            raise PlanError(f"{s['id']}: ovisi o nepoznatom ili kasnijem koraku {d}")
    if not 1 <= s["max_attempts"] <= 5:
        raise PlanError(f"{s['id']}: max_attempts mora biti 1–5")
    if not 5 <= s["max_minutes"] <= 30:
        raise PlanError(f"{s['id']}: max_minutes mora biti 5–30")
    if "max_cost_usd" in s:
        c = s["max_cost_usd"]
        if isinstance(c, bool) or not isinstance(c, (int, float)) or not 0 < c <= MAX_STEP_COST_USD:
            raise PlanError(f"{s['id']}: max_cost_usd mora biti broj u (0, {MAX_STEP_COST_USD:g}] USD")
    if not SAFE_FILTER.match(s["test_filter"]):
        raise PlanError(f"{s['id']}: nedopušteni znakovi u test_filter")
    if s["test_filter"] and s["gate_command"] != "test":
        raise PlanError(f"{s['id']}: test_filter samo uz gate_command 'test'")
    if not s["acceptance"].strip() or not s["goal"].strip():
        raise PlanError(f"{s['id']}: goal i acceptance su obavezni")


def check_steps(steps: list[dict], phases: list[dict], existing_ids: set[str] = frozenset()) -> None:
    known = set(existing_ids)
    numbers = {p["number"] for p in phases}
    for s in steps:
        if s["id"] in known:
            raise PlanError(f"dupli id koraka: {s['id']}")
        check_step(s, known, numbers)
        known.add(s["id"])


def parse_model_json(text: str, schema: dict) -> dict:
    try:
        data = json.loads(text)
    except json.JSONDecodeError as e:
        raise PlanError(f"planer nije vratio ispravan JSON: {e}") from e
    try:
        validate(schema, data, "plan")
    except ToolInputError as e:
        raise PlanError(str(e)) from e
    return data


def to_step(s: dict) -> Step:
    return Step(
        id=s["id"], title=s["title"], goal=s["goal"], agent=s["agent"], model=s["model"],
        files=list(s["files"]), interface=s["interface"], depends_on=list(s["depends_on"]),
        acceptance=s["acceptance"], gate_command=s["gate_command"],
        gate_args=["--tests", s["test_filter"]] if s["test_filter"] else [],
        out_of_scope=s["out_of_scope"], max_attempts=s["max_attempts"], max_minutes=s["max_minutes"],
        max_cost_usd=s.get("max_cost_usd"),
    )


@dataclass
class Plan:
    version: int
    phases: list[dict]
    steps: list[dict]
    history: list[dict]

    def steps_for(self, phase: int) -> list[Step]:
        return [to_step(s) for s in self.steps if s["phase"] == phase]

    def step_ids(self) -> set[str]:
        return {s["id"] for s in self.steps}

    def phase(self, number: int) -> dict | None:
        return next((p for p in self.phases if p["number"] == number), None)


class PlanStore:
    def __init__(self, state_dir: Path, plan_md: Path) -> None:
        self.path = Path(state_dir) / "plan.json"
        self.plan_md = Path(plan_md)

    def exists(self) -> bool:
        return self.path.exists()

    def load(self) -> Plan:
        d = json.loads(self.path.read_text(encoding="utf-8"))
        return Plan(d["version"], d["phases"], d["steps"], d.get("history", []))

    def save(self, plan: Plan, *, approved_by: str, change: str, run_id: str, model: str) -> Plan:
        plan.version += 1
        plan.history.append({"version": plan.version, "approved_by": approved_by, "change": change,
                             "run_id": run_id, "model": model,
                             "at": datetime.now(timezone.utc).isoformat(timespec="seconds")})
        self.path.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.path.with_suffix(".json.tmp")
        tmp.write_text(json.dumps({"version": plan.version, "phases": plan.phases, "steps": plan.steps,
                                   "history": plan.history}, ensure_ascii=False, indent=2), encoding="utf-8")
        tmp.replace(self.path)
        return plan


_MARK = {"done": "x", "blocked": "!", "in_progress": "~"}


def render_markdown(plan: Plan, state: HarnessState) -> str:
    out = ["# PLAN.md — plan gradnje lusql",
           "",
           "Generira ga harness iz `state/plan.json` (ne uređuje se ručno). Svaka promjena plana prolazi",
           "ljudsko odobrenje i bilježi se u povijesti na dnu. Oznake: `[x]` gotovo, `[~]` u tijeku,",
           "`[!]` blokirano (stop & report), `[ ]` čeka.",
           "",
           f"**Aktivna faza:** {state.phase} ({state.phase_status}) · **verzija plana:** {plan.version}",
           "",
           "## Faze",
           "",
           "| Faza | Naziv | Ocjena | Gotovo kad… |",
           "|---|---|---|---|"]
    for p in sorted(plan.phases, key=lambda p: p["number"]):
        out.append(f"| {p['number']} | {p['title']} | {p['grade'] or '—'} | {p['done_criteria']} |")
    for p in sorted(plan.phases, key=lambda p: p["number"]):
        steps = [s for s in plan.steps if s["phase"] == p["number"]]
        if not steps:
            continue
        out += ["", f"## Faza {p['number']} — {p['title']}", "", f"**Cilj:** {p['goal']}", ""]
        for s in steps:
            st = state.steps.get(s["id"])
            mark = _MARK.get(st.status, " ") if st else " "
            gate = " ".join(["./gradlew", s["gate_command"], *(["--tests", s["test_filter"]] if s["test_filter"] else [])])
            out += [f"### [{mark}] {s['id']} — {s['title']}", "",
                    f"- **goal:** {s['goal']}",
                    f"- **sub-agent · model:** {s['agent']} · `{s['model']}` — {s['model_rationale']}",
                    f"- **files:** {', '.join('`' + f + '`' for f in s['files'])}",
                    f"- **interface:** {s['interface']}",
                    f"- **depends on:** {', '.join(s['depends_on']) or 'none'}",
                    f"- **acceptance:** {s['acceptance']} — `{gate}`",
                    f"- **out of scope:** {s['out_of_scope'] or '—'}",
                    f"- **fix budget:** {s['max_attempts']} pokušaja / {s['max_minutes']} min"
                    + (f" / ${s['max_cost_usd']:g}" if "max_cost_usd" in s else "") + ", zatim stop & report",
                    ""]
            if st and st.status == "blocked" and st.last_error:
                out += [f"> **BLOKIRANO:** {st.last_error}", ""]
    out += ["", "## Povijest plana", "", "| Verzija | Promjena | Odobrio | Model | Run | Vrijeme |", "|---|---|---|---|---|---|"]
    for h in plan.history:
        out.append(f"| {h['version']} | {h['change']} | {h['approved_by']} | {h['model']} | {h['run_id']} | {h['at']} |")
    return "\n".join(out) + "\n"
