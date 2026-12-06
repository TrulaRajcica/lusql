"""Naredbe harnessa.

  python -m harness init          početno stanje
  python -m harness status        stanje, faza, koraci, trošak
  python -m harness bootstrap     planer napravi plan (faze 0–8 + koraci Faze 0) → tvoje odobrenje
  python -m harness plan-phase    razrada aktivne faze → tvoje odobrenje
  python -m harness run           izvrši preostale korake aktivne faze (+ phase gate) — ujedno i resume
  python -m harness retry S-101   odblokiraj blokirani korak (uz odobrenje)
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

from .errors import FatalError
from .policy import CliApprover, PolicyDenied
from .state import HarnessState, StateStore

ROOT = Path(__file__).resolve().parents[2]   # korijen projekta AIAA/


def load_dotenv(path: Path) -> None:
    """Minimalno čitanje .env (bez ovisnosti); postojeće varijable okoline imaju prednost."""
    import os
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        if value.strip():
            os.environ.setdefault(key.strip(), value.strip())


def cmd_init(store: StateStore) -> int:
    if store.exists():
        print(f"stanje već postoji (verzija {store.load().version}) — ništa nije promijenjeno")
        return 0
    store.save(HarnessState(), expected_version=0, by="cli", reason="inicijalizacija harnessa")
    print(f"inicijalizirano: {store.path}")
    return 0


def cmd_status(store: StateStore) -> int:
    if not store.exists():
        print("harness još nije inicijaliziran — pokreni `python -m harness init`")
        return 1
    s = store.load()
    print(f"verzija stanja : {s.version}  (zadnje: {s.updated_at}, {s.updated_by}: {s.reason})")
    print(f"faza           : {s.phase} [{s.phase_status}]")
    print(f"trenutni korak : {s.current_step or '—'}")
    print(f"ukupni trošak  : ${s.total_cost_usd:.4f}")
    if s.steps:
        print("koraci:")
        for st in sorted(s.steps.values(), key=lambda x: x.id):
            err = f"  ← {st.last_error}" if st.last_error else ""
            print(f"  {st.id:<8} {st.status:<12} pokušaji={st.attempts}  model={st.model or '—'}{err}")
    return 0


def _orchestrator(root: Path, max_cost: float, gate_mode: str, backend: str = "claude-code"):
    from .orchestrator import Orchestrator
    from .trace import Tracer

    load_dotenv(root / ".env")
    tracer = Tracer(root / "runs")
    print(f"run: {tracer.run_id}  (trace: {tracer.path.relative_to(root)}, backend: {backend}, gate: {gate_mode})")
    gate = None
    if gate_mode == "mcp":
        from .mcp_gate import McpGate
        gate = McpGate(root)
    tracer.event("run.config", backend=backend, gate=gate_mode, max_cost_usd=max_cost)
    if backend == "api":
        from .llm import AnthropicBackend
        return Orchestrator(root, AnthropicBackend(tracer=tracer), CliApprover(), tracer=tracer,
                            gate=gate, max_cost_usd=max_cost)
    from .claude_code import ClaudeCodeBackend, ClaudeCodeStepAgent
    return Orchestrator(root, ClaudeCodeBackend(tracer=tracer), CliApprover(), tracer=tracer, gate=gate,
                        max_cost_usd=max_cost,
                        agent_factory=lambda: ClaudeCodeStepAgent(root, tracer=tracer, max_budget_usd=max_cost))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="harness", description="lusql orkestrator")
    parser.add_argument("--root", type=Path, default=ROOT, help="korijen projekta (zadano: AIAA/)")
    parser.add_argument("--max-cost", type=float, default=5.0, help="najveća cijena po koraku u USD")
    parser.add_argument("--gate", choices=["direct", "mcp"], default="mcp",
                        help="green gate izravno ili preko vlastitog MCP servera (zadano: mcp)")
    parser.add_argument("--backend", choices=["claude-code", "api"],
                        default=os.environ.get("HARNESS_BACKEND", "claude-code"),
                        help="claude-code: `claude -p` na pretplati (zadano); api: Anthropic API s ključem")
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("init", help="napravi početno stanje")
    sub.add_parser("status", help="prikaži stanje")
    sub.add_parser("bootstrap", help="napravi plan (uz odobrenje)")
    sub.add_parser("plan-phase", help="razradi aktivnu fazu (uz odobrenje)")
    sub.add_parser("run", help="izvrši aktivnu fazu / nastavi nakon prekida")
    r = sub.add_parser("retry", help="odblokiraj korak (uz odobrenje)")
    r.add_argument("step_id")
    args = parser.parse_args(argv)

    store = StateStore(args.root / "state")
    if args.cmd == "init":
        return cmd_init(store)
    if args.cmd == "status":
        return cmd_status(store)

    try:
        orch = _orchestrator(args.root, args.max_cost, args.gate, args.backend)
        if args.cmd == "bootstrap":
            plan = orch.bootstrap()
            print(f"plan v{plan.version} odobren i spremljen → PLAN.md")
        elif args.cmd == "plan-phase":
            plan = orch.plan_phase()
            print(f"plan v{plan.version} odobren i spremljen → PLAN.md")
        elif args.cmd == "run":
            rep = orch.run()
            print(f"faza {rep.phase}: gotovo {rep.done or '—'}; trošak ${rep.cost_usd:.4f}")
            if rep.blocked:
                print(f"STOP & REPORT: {rep.blocked} — {rep.reason}")
                return 2
            print("faza zatvorena ✔" if rep.phase_completed else f"faza nije zatvorena: {rep.reason}")
        elif args.cmd == "retry":
            orch.retry(args.step_id)
            print(f"{args.step_id} odblokiran")
    except PolicyDenied as e:
        print(f"nije odobreno: {e}")
        return 3
    except FatalError as e:
        print(f"greška: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
