"""Sažetak izvođenja: koje sesije su gradnja, troškovi po ulozi i modelu, trajanja, neuspjesi, evali."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from harness import report

MCP = "mcp__lusql-harness__"


def ev(ts: str, kind: str, **kw) -> dict:
    return {"ts": f"2026-12-14T{ts}+00:00", "kind": kind, "agent_id": None, "agent_type": None,
            "step_id": None, "attempt": None, **kw}


def tool(ts, name, ms=10, ok=True, **inp):
    return ev(ts, "tool", tool=name, input=inp, ok=ok, duration_ms=ms)


def sub(ts, kind, aid, atype, **kw):
    return ev(ts, kind, agent_id=aid, agent_type=atype, **kw)


def write_jsonl(path: Path, events: list[dict], tail: str = "") -> None:
    path.write_text("".join(json.dumps(e) + "\n" for e in events) + tail, encoding="utf-8")


LOG = """# LOG

## PLAN — Plan v1 odobren   (2026-12-14 10:01 UTC)
- **ishod:** INFO

## S-001 — Prvi korak   (2026-12-14 10:10 UTC)
- **ishod:** PASS
- **pokušaji:** 1

## S-002 — Drugi korak   (2026-12-14 10:20 UTC)
- **ishod:** PASS
- **pokušaji:** 2

## ODSTUPANJE — Recenzija faze 0: PROBLEMI   (2026-12-14 10:25 UTC)
- **ishod:** ODSTUPANJE

## INFO — Recenzija faze 0: OK   (2026-12-14 10:27 UTC)
- **ishod:** INFO

## FAZA 0 — Faza zelena i zatvorena   (2026-12-14 10:30 UTC)
- **ishod:** INFO

## S-101 — Korak faze 1   (2026-12-14 11:10 UTC)
- **ishod:** PASS
- **pokušaji:** 1

## FAZA 1 — Faza zelena i zatvorena   (2026-12-14 11:30 UTC)
- **ishod:** INFO
"""


@pytest.fixture
def root(tmp_path: Path) -> Path:
    (tmp_path / "state").mkdir()
    (tmp_path / "runs").mkdir()
    agents = tmp_path / ".claude" / "agents"
    agents.mkdir(parents=True)
    for a in ("planner", "reviewer", "engine-agent", "test-agent"):
        (agents / f"{a}.md").write_text("---\n---\n", encoding="utf-8")
    plan = {"version": 3, "phases": [{"number": 0}, {"number": 1}, {"number": 2}],
            "steps": [{"id": "S-001", "phase": 0, "model": "claude-sonnet-5-5"},
                      {"id": "S-002", "phase": 0, "model": "claude-sonnet-5-5"},
                      {"id": "S-101", "phase": 1, "model": "claude-haiku-5-5"}]}
    state = {"version": 9, "phase": 2, "phase_status": "planning", "updated_at": "2026-12-14T11:30:00+00:00",
             "total_cost_usd": 4.6,
             "steps": {"S-001": {"status": "done", "attempts": 1, "model": "claude-sonnet-5-5"},
                       "S-002": {"status": "done", "attempts": 2, "model": "claude-opus-5-5"},   # eskaliran
                       "S-101": {"status": "done", "attempts": 1, "model": "claude-haiku-5-5"}}}
    (tmp_path / "state" / "plan.json").write_text(json.dumps(plan), encoding="utf-8")
    (tmp_path / "state" / "state.json").write_text(json.dumps(state), encoding="utf-8")
    (tmp_path / "LOG.md").write_text(LOG, encoding="utf-8")

    # faza 0: planer, dva koraka (S-002 s dva step_finish), recenzent, odobrenja
    write_jsonl(tmp_path / "runs" / "a-faza0.jsonl", [
        ev("10:00:00.000", "session.sessionstart"),
        sub("10:00:10.000", "subagent.start", "p1", "planner"),
        sub("10:00:40.000", "subagent.stop", "p1", "planner", model="claude-opus-5-5", cost_usd=2.0),
        ev("10:00:50.000", "policy", tool=MCP + "plan_save", decision="ask"),
        tool("10:01:50.000", MCP + "plan_save"),                                       # 60 s čekanja
        tool("10:02:00.000", MCP + "step_start", step_id="S-001"),
        sub("10:02:05.000", "subagent.start", "w1", "engine-agent", step_id="S-001"),
        sub("10:03:05.000", "policy", "w1", "engine-agent", tool="Grep", decision="deny", reason="bez putanje"),
        sub("10:04:00.000", "subagent.stop", "w1", "engine-agent", step_id="S-001", model="claude-sonnet-5-5",
            cost_usd=0.5),
        tool("10:05:00.000", MCP + "step_finish", ms=4000, step_id="S-001"),           # korak 180 s, gate 4 s
        tool("10:06:00.000", MCP + "step_start", step_id="S-002"),
        sub("10:06:30.000", "subagent.stop", "w2", "test-agent", step_id="S-002", model="claude-sonnet-5-5",
            cost_usd=0.25),
        tool("10:07:00.000", MCP + "step_finish", ms=2000, ok=False, step_id="S-002"),
        sub("10:08:00.000", "subagent.stop", "w3", "test-agent", step_id="S-002", model="claude-opus-5-5",
            cost_usd=0.75),
        tool("10:09:00.000", MCP + "step_finish", ms=3000, step_id="S-002"),           # korak 180 s, gate 5 s
        sub("10:20:00.000", "subagent.stop", "r1", "reviewer", model="claude-sonnet-5-5", cost_usd=0.1),
        ev("10:29:00.000", "policy", tool=MCP + "phase_complete", decision="ask"),
        tool("10:29:30.000", MCP + "phase_complete"),
        ev("10:30:00.000", "session.stop"),
    ])
    # faza 1
    write_jsonl(tmp_path / "runs" / "b-faza1.jsonl", [
        ev("11:00:00.000", "session.sessionstart"),
        sub("11:00:30.000", "subagent.stop", "p2", "planner", model="claude-opus-5-5", cost_usd=1.0),
        tool("11:05:00.000", MCP + "step_start", step_id="S-101"),
        sub("11:05:30.000", "subagent.stop", "w4", "engine-agent", step_id="S-101", model="claude-haiku-5-5",
            cost_usd=0.01),
        tool("11:06:00.000", MCP + "step_finish", ms=1000, step_id="S-101"),
        ev("11:30:00.000", "policy", tool=MCP + "phase_complete", decision="ask"),     # bez završetka
    ])
    # razvoj harnessa: tuđi sub-agent i step_id iz stanja — ne smije ući u sažetak
    write_jsonl(tmp_path / "runs" / "c-razvoj.jsonl", [
        ev("10:05:00.000", "session.sessionstart"),
        ev("10:05:30.000", "policy", tool="Bash", decision="deny", reason="pristup .env", step_id="S-001"),
        sub("10:06:00.000", "subagent.stop", "x1", "Explore", model="claude-opus-5-5", cost_usd=9.0),
    ])
    # faza 2 u tijeku: planer radi, nijedan korak još; zadnji red nedovršen
    write_jsonl(tmp_path / "runs" / "d-faza2.jsonl", [
        ev("12:00:00.000", "session.sessionstart"),
        sub("12:00:05.000", "subagent.start", "p3", "planner"),
        tool("12:09:00.000", "Read", file_path="PLAN.md"),
    ], tail='{"ts": "2026-12-14T12:09:01')

    res = tmp_path / "evals" / "results" / "v1-x"
    res.mkdir(parents=True)
    (res / "meta.json").write_text(json.dumps({"suite": "v1", "pilot": False}), encoding="utf-8")
    write_jsonl(res / "results.jsonl", [
        {"run": "A1", "score": {"success": True}, "infra": False,
         "facts": {"duration_s": 30, "orchestrator_cost_usd": 0.2, "subagent_cost_usd": 0.05}},
        {"run": "A2", "score": {"success": False}, "infra": True,
         "facts": {"duration_s": 90, "orchestrator_cost_usd": 0.3, "subagent_cost_usd": 0.1}},
    ])
    (tmp_path / "evals" / "results" / "validate-v2-x").mkdir()                       # bez meta.json → preskače
    return tmp_path


def test_sesije_gradnje_i_faza_u_tijeku(root):
    d = report.load(root)
    assert [(s.id, s.phase, s.in_progress) for s in d.sessions] == [
        ("a-faza0", 0, False), ("b-faza1", 1, False), ("d-faza2", 2, True)]


def test_trosak_po_ulozi_bez_tudih_agenata(root):
    d = report.load(root)
    runs = [r for s in d.sessions for r in report.subagent_runs(d, s)]
    by_role = {}
    for r in runs:
        by_role[r["role"]] = by_role.get(r["role"], 0) + r["cost"]
    assert by_role == pytest.approx({"planer": 3.0, "radnik": 1.51, "recenzent": 0.1})
    assert all(r["type"] != "Explore" for r in runs)
    planner = next(r for r in runs if r["type"] == "planner")
    assert planner["seconds"] == 30


def test_trajanje_koraka_i_gatea(root):
    t = report.step_timings(report.load(root))
    assert t["S-001"]["seconds"] == 180 and t["S-001"]["gate_s"] == 4
    assert t["S-002"]["seconds"] == 180 and t["S-002"]["gate_s"] == 5 and t["S-002"]["finishes"] == 2
    assert t["S-101"]["seconds"] == 60


def test_cekanje_na_covjeka(root):
    d = report.load(root)
    w0 = report.human_waits(d.sessions[0])
    assert [(w["tool"], w["seconds"]) for w in w0] == [("plan_save", 60), ("phase_complete", 30)]
    w1 = report.human_waits(d.sessions[1])
    assert w1 == [{"tool": "phase_complete", "seconds": None, "done": False}]


def test_dokument(root):
    text = report.render(report.load(root))
    assert "| koraci gotovi / u stanju | 3 / 3 |" in text
    assert "| gotovo iz prvog pokušaja | 2 / 3 |" in text
    assert "| trošak sub-agenata (trace) | $4.61 |" in text                         # bez Explore ($9)
    assert "| 0 | 2 | 3 | 30.0 | 6.0 | 9 | 1.5 | $1.50 | $2.00 | $0.10 | $3.60 | 1 | 2 |" in text
    assert "| 2 (u tijeku) | 0 | 0 |" in text
    assert "| koraci s više pokušaja | S-002 |" in text
    assert "| eskalacija modela (završni model ≠ planirani) | S-002 |" in text
    assert "| recenzije faza | 0: PROBLEMI; 0: OK |" in text
    assert "| pozivi alata s greškom | `mcp__lusql-harness__step_finish` 1 |" in text
    assert "| ask bez završetka (odbijeno ili prekinuto) | `phase_complete` |" in text
    assert "| engine-agent | `Grep` | 1 |" in text and "pristup .env" not in text
    # evali: trošak orkestratora već sadrži sub-agente; validate-* bez meta.json se preskače
    assert "| v1-x | v1 | ne | 2 | 1/2 | 1 | 2.0 | 1.5 | $0.50 |" in text
    assert "validate-v2-x" not in text


def test_isti_ulaz_isti_izlaz_i_zapis_u_datoteku(root):
    assert report.main(["--root", str(root), "--out", "docs.md"]) == 0
    first = (root / "docs.md").read_text(encoding="utf-8")
    assert report.main(["--root", str(root), "--out", "docs.md"]) == 0
    assert (root / "docs.md").read_text(encoding="utf-8") == first
    assert first == report.render(report.load(root))


def test_prazan_projekt_bez_sesija(tmp_path):
    (tmp_path / "state").mkdir()
    (tmp_path / "runs").mkdir()
    (tmp_path / "state" / "plan.json").write_text('{"steps": []}', encoding="utf-8")
    (tmp_path / "state" / "state.json").write_text('{"version": 0, "steps": {}}', encoding="utf-8")
    text = report.render(report.load(tmp_path))
    assert "| koraci gotovi / u stanju | 0 / 0 |" in text
