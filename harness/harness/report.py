"""Sažetak izvođenja gradnje: trošak, trajanje i neuspjesi po fazi, modelu i ulozi.

Čita samo ono što harness ionako zapisuje: runs/*.jsonl (trace hookova), LOG.md, state/state.json,
state/plan.json, .claude/agents/*.md i evals/results/*. Ne mijenja ništa osim izlazne datoteke.
Izlaz ovisi samo o tim datotekama (nema "generirano u" vremena), pa ponovno pokretanje nad istim
stanjem daje bajt-identičan dokument.

    python -m harness.report                          # ispis na stdout
    python -m harness.report --out docs/izvodenje.md

Sesija gradnje je ona u kojoj orkestrator zove step_start, ili sesija s planerom koja je počela nakon
zatvaranja zadnje faze (faza u tijeku). Ostale sesije (npr. razvoj harnessa) nisu u sažetku.
"""

from __future__ import annotations

import argparse
import json
import re
import statistics
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path

MCP = "mcp__lusql-harness__"
HUMAN_TOOLS = {MCP + "plan_save", MCP + "step_retry", MCP + "phase_complete"}
ROLES = {"planner": "planer", "reviewer": "recenzent"}
LOG_HEAD = re.compile(r"^## (\S+) — (.*?)\s+\((\d{4}-\d\d-\d\d \d\d:\d\d) UTC\)\s*$")
LOG_FIELD = re.compile(r"^- \*\*(.+?):\*\* (.*)$")


def _ts(s: str) -> datetime:
    return datetime.fromisoformat(s.replace("Z", "+00:00"))


def _read_jsonl(path: Path) -> list[dict]:
    out = []
    for line in path.read_text(encoding="utf-8").splitlines():
        try:
            e = json.loads(line)
        except ValueError:
            continue                       # nedovršen zadnji red dok sesija još piše
        if isinstance(e, dict) and e.get("ts"):
            out.append(e)
    return out


@dataclass
class Session:
    id: str
    events: list[dict]
    phase: int | None = None
    in_progress: bool = False

    @property
    def start(self) -> datetime:
        return _ts(self.events[0]["ts"])

    @property
    def end(self) -> datetime:
        return _ts(self.events[-1]["ts"])

    def tools(self, name: str) -> list[dict]:
        return [e for e in self.events if e.get("kind") == "tool" and e.get("tool") == name]


@dataclass
class LogEntry:
    kind: str
    title: str
    at: datetime
    fields: dict = field(default_factory=dict)


def parse_log(text: str) -> list[LogEntry]:
    entries: list[LogEntry] = []
    for line in text.splitlines():
        m = LOG_HEAD.match(line)
        if m:
            entries.append(LogEntry(m[1], m[2], datetime.fromisoformat(m[3] + "+00:00")))
            continue
        f = LOG_FIELD.match(line)
        if f and entries:
            entries[-1].fields.setdefault(f[1], f[2])
    return entries


@dataclass
class Data:
    plan: dict
    state: dict
    log: list[LogEntry]
    sessions: list[Session]
    agents: set[str]
    evals: list[dict]

    @property
    def step_phase(self) -> dict[str, int]:
        return {s["id"]: s["phase"] for s in self.plan.get("steps", [])}


def load(root: Path) -> Data:
    plan = json.loads((root / "state" / "plan.json").read_text(encoding="utf-8"))
    state = json.loads((root / "state" / "state.json").read_text(encoding="utf-8"))
    log = parse_log((root / "LOG.md").read_text(encoding="utf-8")) if (root / "LOG.md").exists() else []
    agents = {p.stem for p in (root / ".claude" / "agents").glob("*.md")}
    step_phase = {s["id"]: s["phase"] for s in plan.get("steps", [])}
    closed = [e.at for e in log if e.kind == "FAZA"]
    last_close = max(closed) if closed else None

    sessions = []
    for p in sorted((root / "runs").glob("*.jsonl")):
        ev = sorted(_read_jsonl(p), key=lambda e: e["ts"])
        if not ev:
            continue
        s = Session(p.stem, ev)
        started = [(e.get("input") or {}).get("step_id") for e in s.tools(MCP + "step_start")]
        phases = [step_phase[i] for i in started if i in step_phase]
        has_planner = any(e.get("agent_type") == "planner" for e in ev)
        if phases:
            s.phase = Counter(phases).most_common(1)[0][0]
        elif has_planner and (last_close is None or s.start > last_close):
            s.phase, s.in_progress = state.get("phase"), True
        else:
            continue
        sessions.append(s)
    sessions.sort(key=lambda s: (s.phase if s.phase is not None else 99, s.start))

    evals = []
    res_root = root / "evals" / "results"
    for d in sorted(res_root.glob("*")) if res_root.exists() else []:
        if not (d / "meta.json").exists() or not (d / "results.jsonl").exists():
            continue
        meta = json.loads((d / "meta.json").read_text(encoding="utf-8"))
        evals.append({"dir": d.name, "meta": meta, "results": _read_jsonl_plain(d / "results.jsonl")})
    return Data(plan, state, log, sessions, agents, evals)


def _read_jsonl_plain(path: Path) -> list[dict]:
    out = []
    for line in path.read_text(encoding="utf-8").splitlines():
        try:
            out.append(json.loads(line))
        except ValueError:
            continue
    return out


# --- izračun ----------------------------------------------------------------

def _role(agent_type: str | None) -> str:
    return ROLES.get(agent_type or "", "radnik")


def subagent_runs(d: Data, s: Session) -> list[dict]:
    """Završeni sub-agenti gradnje u sesiji: tip, model, korak, trošak, trajanje (start→stop po agent_id)."""
    starts = {e["agent_id"]: _ts(e["ts"]) for e in s.events if e.get("kind") == "subagent.start" and e.get("agent_id")}
    out = []
    for e in s.events:
        if e.get("kind") != "subagent.stop" or e.get("agent_type") not in d.agents:
            continue
        t0 = starts.get(e.get("agent_id"))
        out.append({"type": e["agent_type"], "role": _role(e["agent_type"]), "model": e.get("model"),
                    "step": e.get("step_id"), "cost": float(e.get("cost_usd") or 0),
                    "seconds": (_ts(e["ts"]) - t0).total_seconds() if t0 else None})
    return out


def step_timings(d: Data) -> dict[str, dict]:
    """Po koraku: trajanje od prvog step_start do zadnjeg step_finish i vrijeme gatea (step_finish)."""
    out: dict[str, dict] = {}
    for s in d.sessions:
        for e in s.events:
            if e.get("kind") != "tool" or e.get("tool") not in (MCP + "step_start", MCP + "step_finish"):
                continue
            sid = (e.get("input") or {}).get("step_id")
            if not sid:
                continue
            t = out.setdefault(sid, {"start": None, "finish": None, "gate_s": 0.0, "finishes": 0})
            ts = _ts(e["ts"])
            if e["tool"].endswith("step_start"):
                t["start"] = t["start"] or ts
            else:
                t["finish"] = ts
                t["finishes"] += 1
                t["gate_s"] += (e.get("duration_ms") or 0) / 1000
    for t in out.values():
        t["seconds"] = (t["finish"] - t["start"]).total_seconds() if t["start"] and t["finish"] else None
    return out


def human_waits(s: Session) -> list[dict]:
    """Za svaki ask alat: od odluke hooka do završetka alata (čekanje na čovjeka + izvršavanje)."""
    out, pending = [], []
    for e in s.events:
        if e.get("kind") == "policy" and e.get("decision") == "ask" and e.get("tool") in HUMAN_TOOLS:
            pending.append(e)
        elif e.get("kind") == "tool" and pending and e.get("tool") == pending[0]["tool"]:
            p = pending.pop(0)
            out.append({"tool": p["tool"][len(MCP):], "seconds": (_ts(e["ts"]) - _ts(p["ts"])).total_seconds(),
                        "done": True})
    out += [{"tool": p["tool"][len(MCP):], "seconds": None, "done": False} for p in pending]
    return out


def _pct(vals: list[float], q: float) -> float:
    vals = sorted(vals)
    return vals[min(len(vals) - 1, int(round(q * (len(vals) - 1))))]


def _m(sec: float | None) -> str:
    return "—" if sec is None else f"{sec / 60:.1f}"


def _d(sec: float) -> str:
    return f"{sec:.0f} s" if sec < 60 else f"{sec / 60:.1f} min"


def _usd(x: float) -> str:
    return f"${x:.2f}"


def _row(*cells) -> str:
    return "| " + " | ".join(str(c) for c in cells) + " |"


def render(d: Data) -> str:
    sp = d.step_phase
    steps_state = d.state.get("steps", {})
    plan_model = {s["id"]: s.get("model") for s in d.plan.get("steps", [])}
    timings = step_timings(d)
    log_steps = {e.kind: e for e in d.log if e.kind.startswith("S-")}
    runs_by_session = {s.id: subagent_runs(d, s) for s in d.sessions}
    all_runs = [r for rs in runs_by_session.values() for r in rs]

    L: list[str] = []
    L += ["# Sažetak izvođenja gradnje", "",
          "> Generirano naredbom `python -m harness.report --out docs/izvodenje.md` iz `runs/*.jsonl`, `LOG.md`,",
          "> `state/` i `evals/results/`. Ne uređuje se ručno: nakon svake faze pokreni naredbu ponovno.", "",
          f"Stanje: verzija {d.state.get('version')}, faza {d.state.get('phase')} ({d.state.get('phase_status')}), "
          f"{d.state.get('updated_at')}.", "",
          "Trošak je API-ekvivalent (cijene iz `harness/harness/models.py`) za **sub-agente**. Trošak glavne sesije",
          "(orkestratora) nije u traceu, jer ga hookovi ne vide.", ""]

    # --- ukupno
    done = [i for i, st in steps_state.items() if st.get("status") == "done"]
    attempts = sum(int(st.get("attempts") or 0) for st in steps_state.values())
    first_try = sum(1 for i in done if int(steps_state[i].get("attempts") or 0) == 1)
    total_cost = sum(r["cost"] for r in all_runs)
    wall = sum((s.end - s.start).total_seconds() for s in d.sessions)
    denies = sum(1 for s in d.sessions for e in s.events if e.get("kind") == "policy" and e.get("decision") == "deny")
    L += ["## Ukupno", "", "| Mjera | Vrijednost |", "|---|---|",
          _row("sesije gradnje", f"{len(d.sessions)} (" + ", ".join(
              f"faza {s.phase}{' u tijeku' if s.in_progress else ''}" for s in d.sessions) + ")"),
          _row("koraci gotovi / u stanju", f"{len(done)} / {len(steps_state)}"),
          _row("pokušaji ukupno", attempts),
          _row("gotovo iz prvog pokušaja", f"{first_try} / {len(done)}"),
          _row("stvarno vrijeme sesija gradnje", f"{_m(wall)} min"),
          _row("trošak sub-agenata (trace)", _usd(total_cost)),
          _row("trošak u stanju harnessa (`total_cost_usd`)", _usd(float(d.state.get("total_cost_usd") or 0))),
          _row("odbijanja hookova (deny)", denies), ""]

    # --- po fazi
    L += ["## Po fazi", "",
          "Vrijeme sesije je od prvog do zadnjeg događaja u traceu, pa uključuje i čekanje na čovjeka. "
          "\"Koraci\" je zbroj trajanja koraka (step_start → zadnji step_finish), a \"gate\" je vrijeme unutar "
          "step_finish.", "",
          _row("Faza", "Koraci", "Pokušaji", "Sesija (min)", "Koraci (min)", "Gate (s)", "Čekanje na čovjeka (min)",
               "Radnici", "Planer", "Recenzent", "Ukupno", "Deny", "Ask"),
          "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|"]
    for s in d.sessions:
        ids = [i for i in steps_state if sp.get(i) == s.phase]
        runs = runs_by_session[s.id]
        by_role = defaultdict(float)
        for r in runs:
            by_role[r["role"]] += r["cost"]
        st_secs = [timings[i]["seconds"] for i in ids if i in timings and timings[i]["seconds"] is not None]
        gate = sum(timings[i]["gate_s"] for i in ids if i in timings)
        waits = [w["seconds"] for w in human_waits(s) if w["seconds"] is not None]
        pol = Counter(e.get("decision") for e in s.events if e.get("kind") == "policy")
        label = f"{s.phase}{' (u tijeku)' if s.in_progress else ''}"
        L.append(_row(label, len(ids), sum(int(steps_state[i].get("attempts") or 0) for i in ids),
                      _m((s.end - s.start).total_seconds()), _m(sum(st_secs)) if st_secs else "—",
                      f"{gate:.0f}" if gate else "—", _m(sum(waits)) if waits else "—",
                      _usd(by_role["radnik"]), _usd(by_role["planer"]), _usd(by_role["recenzent"]),
                      _usd(sum(by_role.values())), pol.get("deny", 0), pol.get("ask", 0)))
    L.append("")

    # --- po modelu (koraci)
    L += ["## Po modelu (koraci)", "",
          "Model je onaj s kojim je korak završio. Trošak je zbroj radnika na tom koraku.", "",
          _row("Model", "Koraci", "Pokušaji", "Trošak", "Po koraku", "Medijan trajanja (min)", "Najdulji korak"),
          "|---|---:|---:|---:|---:|---:|---|"]
    worker_cost = defaultdict(float)
    for r in all_runs:
        if r["role"] == "radnik" and r["step"]:
            worker_cost[r["step"]] += r["cost"]
    by_model = defaultdict(list)
    for i, st in steps_state.items():
        by_model[st.get("model") or "?"].append(i)
    for model in sorted(by_model):
        ids = by_model[model]
        cost = sum(worker_cost[i] for i in ids)
        secs = {i: timings[i]["seconds"] for i in ids if i in timings and timings[i]["seconds"] is not None}
        longest = max(secs, key=secs.get) if secs else None
        L.append(_row(f"`{model}`", len(ids), sum(int(steps_state[i].get("attempts") or 0) for i in ids),
                      _usd(cost), _usd(cost / len(ids)), _m(statistics.median(secs.values())) if secs else "—",
                      f"{longest} ({_m(secs[longest])} min)" if longest else "—"))
    L.append("")

    # --- po ulozi
    L += ["## Po ulozi (svi sub-agenti)", "",
          _row("Uloga", "Pokretanja", "Modeli", "Trošak", "Udio", "Ukupno vrijeme (min)"), "|---|---:|---|---:|---:|---:|"]
    roles = defaultdict(list)
    for r in all_runs:
        roles[r["role"]].append(r)
    for role in ("planer", "radnik", "recenzent"):
        rs = roles.get(role, [])
        cost = sum(r["cost"] for r in rs)
        secs = [r["seconds"] for r in rs if r["seconds"] is not None]
        models = ", ".join(f"`{m}`" for m in sorted({r["model"] for r in rs if r["model"]}))
        L.append(_row(role, len(rs), models or "—", _usd(cost),
                      f"{100 * cost / total_cost:.0f} %" if total_cost else "—", _m(sum(secs)) if secs else "—"))
    L.append("")

    # --- latencija
    all_secs = [t["seconds"] for t in timings.values() if t["seconds"] is not None]
    gates = [t["gate_s"] / t["finishes"] for t in timings.values() if t["finishes"]]
    planners = [r["seconds"] for r in roles.get("planer", []) if r["seconds"] is not None]
    waits = [w for s in d.sessions for w in human_waits(s)]
    L += ["## Latencija", "", _row("Što", "n", "Medijan", "p90", "Najdulje"), "|---|---:|---:|---:|---:|"]
    for name, vals in (("korak (step_start → step_finish)", all_secs), ("gate po pozivu step_finish", gates),
                       ("planer po pokretanju", planners),
                       ("ljudsko odobrenje (ask → završetak alata)", [w["seconds"] for w in waits if w["done"]])):
        if vals:
            L.append(_row(name, len(vals), _d(statistics.median(vals)), _d(_pct(vals, 0.9)), _d(max(vals))))
        else:
            L.append(_row(name, 0, "—", "—", "—"))
    L.append("")

    # --- neuspjesi
    outcomes = Counter(e.fields.get("ishod", "?").split(" ")[0] for e in log_steps.values())
    retried = [i for i, st in steps_state.items() if int(st.get("attempts") or 0) > 1]
    escalated = [i for i, st in steps_state.items() if st.get("model") and plan_model.get(i)
                 and st["model"] != plan_model[i]]
    not_done = {i: st.get("status") for i, st in steps_state.items() if st.get("status") != "done"}
    tool_err = Counter(e.get("tool") for s in d.sessions for e in s.events if e.get("kind") == "tool" and e.get("ok") is False)
    deny_by = Counter()
    deny_reason = Counter()
    for s in d.sessions:
        for e in s.events:
            if e.get("kind") == "policy" and e.get("decision") == "deny":
                deny_by[(e.get("agent_type") or "orkestrator", e.get("tool"))] += 1
                r = e.get("reason") or ""
                deny_reason[r if len(r) <= 110 else r[:110].rsplit(" ", 1)[0] + " …"] += 1
    unanswered = [w for w in waits if not w["done"]]
    deviations = [e for e in d.log if e.kind == "ODSTUPANJE"]
    reviews = [e for e in d.log if "Recenzija" in e.title]
    L += ["## Neuspjesi i odstupanja", "", "| Mjera | Vrijednost |", "|---|---|",
          _row("ishodi koraka u LOG-u", ", ".join(f"{k} {v}" for k, v in sorted(outcomes.items())) or "—"),
          _row("koraci s više pokušaja", ", ".join(retried) or "nijedan"),
          _row("eskalacija modela (završni model ≠ planirani)", ", ".join(escalated) or "nijedna"),
          _row("koraci koji nisu gotovi", ", ".join(f"{i} ({v})" for i, v in sorted(not_done.items())) or "nijedan"),
          _row("odstupanja u LOG-u", "; ".join(f"{e.title} ({e.at:%Y-%m-%d %H:%M})" for e in deviations) or "nijedno"),
          _row("recenzije faza", "; ".join(e.title.replace("Recenzija faze ", "") for e in reviews) or "—"),
          _row("pozivi alata s greškom", ", ".join(f"`{k}` {v}" for k, v in tool_err.most_common()) or "nijedan"),
          _row("ask bez završetka (odbijeno ili prekinuto)",
               ", ".join(f"`{w['tool']}`" for w in unanswered) or "nijedan"), ""]
    if deny_by:
        L += ["**Odbijanja hookova po agentu i alatu:**", "", _row("Tko", "Alat", "Broj"), "|---|---|---:|"]
        L += [_row(who, f"`{tool}`", n) for (who, tool), n in sorted(deny_by.items(), key=lambda x: (-x[1], x[0]))]
        L += ["", "**Najčešći razlozi:**", ""]
        L += [f"- {n}× {r}" for r, n in deny_reason.most_common(5)]
        L.append("")

    # --- evali
    if d.evals:
        L += ["## Evaluacije", "", _row("Run", "Skup", "Pilot", "Runova", "Uspjeh", "Infra prekid", "Trajanje (min)",
                                        "Najdulji run (min)", "Trošak"), "|---|---|---|---:|---:|---:|---:|---:|---:|"]
        for ev in d.evals:
            rs = ev["results"]
            dur = [float((r.get("facts") or {}).get("duration_s") or 0) for r in rs]
            # total_cost_usd iz `claude -p` već uključuje sub-agente te sesije (ne zbrajati dvaput)
            cost = sum(float((r.get("facts") or {}).get("orchestrator_cost_usd") or 0) for r in rs)
            ok = sum(1 for r in rs if (r.get("score") or {}).get("success"))
            L.append(_row(ev["dir"], ev["meta"].get("suite"), "da" if ev["meta"].get("pilot") else "ne", len(rs),
                          f"{ok}/{len(rs)}", sum(1 for r in rs if r.get("infra")), _m(sum(dur)),
                          _m(max(dur)) if dur else "—", _usd(cost)))
        L.append("")
    return "\n".join(L).rstrip() + "\n"


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(prog="python -m harness.report", description=__doc__.splitlines()[0])
    ap.add_argument("--root", default=None, help="korijen projekta (zadano: dvije razine iznad paketa)")
    ap.add_argument("--out", default=None, help="zapiši u datoteku umjesto na stdout")
    a = ap.parse_args(argv)
    root = Path(a.root).resolve() if a.root else Path(__file__).resolve().parents[2]
    text = render(load(root))
    if a.out:
        out = Path(a.out)
        (out if out.is_absolute() else root / out).write_text(text, encoding="utf-8")
    else:
        print(text, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
