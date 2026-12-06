"""Naredbe harnessa: `python -m harness status | init`."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from .state import HarnessState, StateStore

ROOT = Path(__file__).resolve().parents[2]   # korijen projekta AIAA/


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


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="harness", description="lusql orkestrator")
    parser.add_argument("--root", type=Path, default=ROOT, help="korijen projekta (zadano: AIAA/)")
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("init", help="napravi početno stanje")
    sub.add_parser("status", help="prikaži stanje")
    args = parser.parse_args(argv)

    store = StateStore(args.root / "state")
    return {"init": cmd_init, "status": cmd_status}[args.cmd](store)


if __name__ == "__main__":
    sys.exit(main())
