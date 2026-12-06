"""Strukturirani traceovi: jedan JSONL redak po događaju, s run/parent poveznicama.

Svaki span ima run_id, span_id i parent_id, pa se iz datoteke može rekonstruirati stablo
pokretanja: run → faza → korak → pokušaj → poziv modela / alata / gate.
"""

from __future__ import annotations

import json
import time
import uuid
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator


def new_id() -> str:
    return uuid.uuid4().hex[:12]


class Tracer:
    def __init__(self, runs_dir: Path, run_id: str | None = None, parent_id: str | None = None) -> None:
        self.run_id = run_id or datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ") + "-" + new_id()[:6]
        self.path = Path(runs_dir) / f"{self.run_id}.jsonl"
        self.path.parent.mkdir(parents=True, exist_ok=True)
        # parent_id: kad trace nastavlja drugi proces (npr. MCP server agenta), događaji se kače pod span pozivatelja
        self._stack: list[str] = [parent_id] if parent_id else []

    @property
    def current_span(self) -> str | None:
        return self._stack[-1] if self._stack else None

    def event(self, kind: str, **data: Any) -> dict:
        rec = {
            "ts": datetime.now(timezone.utc).isoformat(timespec="milliseconds"),
            "run_id": self.run_id,
            "span_id": new_id(),
            "parent_id": self._stack[-1] if self._stack else None,
            "kind": kind,
            **data,
        }
        with open(self.path, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False, default=str) + "\n")
        return rec

    @contextmanager
    def span(self, kind: str, **data: Any) -> Iterator[dict]:
        """Otvori span; događaji unutar njega dobivaju ga kao parent. Na izlazu bilježi trajanje i ishod."""
        start = self.event(f"{kind}.start", **data)
        self._stack.append(start["span_id"])
        t0 = time.monotonic()
        result: dict = {}
        try:
            yield result
        except BaseException as e:
            self._stack.pop()
            self.event(f"{kind}.end", ok=False, error=f"{type(e).__name__}: {e}",
                       duration_s=round(time.monotonic() - t0, 3), start_span=start["span_id"])
            raise
        self._stack.pop()
        self.event(f"{kind}.end", ok=result.get("ok", True), duration_s=round(time.monotonic() - t0, 3),
                   start_span=start["span_id"], **{k: v for k, v in result.items() if k != "ok"})

    def read(self) -> list[dict]:
        if not self.path.exists():
            return []
        return [json.loads(line) for line in self.path.read_text(encoding="utf-8").splitlines() if line]
