"""Strukturirani traceovi: jedan JSONL redak po događaju, s run/parent poveznicama.

Svaki span ima run_id, span_id i parent_id, pa se iz datoteke može rekonstruirati stablo
pokretanja: run → faza → korak → pokušaj → poziv modela / alata / gate.

Hash lanac: svaki događaj nosi "prev" = sha256 prethodnog retka iste datoteke (prvi: GENESIS).
Izmjena ili brisanje bilo kojeg ranijeg retka prekida lanac (verify_chain). Hookovi pišu iz više
procesa istodobno, pa se čitanje zadnjeg retka i dopisivanje rade pod ekskluzivnim zaključavanjem.
Sidro: step_finish upisuje hash zadnjeg retka (head) u LOG.md, koji je zaštićen svojim hashom, pa ni
ponovno izračunat lanac ne prolazi neopaženo.
"""

from __future__ import annotations

import fcntl
import hashlib
import json
import time
import uuid
from contextlib import contextmanager
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

GENESIS = "0" * 64


def new_id() -> str:
    return uuid.uuid4().hex[:12]


def agent_span_id(run_id: str, agent_id: str) -> str:
    """Span sub-agenta, izveden iz sesije i agenta. Hookovi su zasebni procesi bez zajedničke memorije, pa
    `subagent.start` dobiva baš ovaj span_id, a svaki kasniji događaj istog sub-agenta ga dobiva kao parent_id.
    Stablo run → sub-agent → poziv alata zato se može rekonstruirati bez pretraživanja datoteke."""
    return hashlib.sha256(f"{run_id}:{agent_id}".encode()).hexdigest()[:12]


def line_hash(line: str) -> str:
    return hashlib.sha256(line.rstrip("\n").encode("utf-8")).hexdigest()


def _last_line(f) -> str | None:
    """Zadnji neprazni redak otvorene datoteke (čita od kraja u blokovima)."""
    f.seek(0, 2)
    end = f.tell()
    if end == 0:
        return None
    buf, pos = b"", end
    while pos > 0:
        step = min(4096, pos)
        pos -= step
        f.seek(pos)
        buf = f.read(step) + buf
        lines = buf.rstrip(b"\n").split(b"\n")
        if len(lines) > 1 or pos == 0:
            return lines[-1].decode("utf-8", errors="replace")
    return None


def head(path: Path) -> str | None:
    """Hash zadnjeg retka trace datoteke — sidro koje workflow upisuje u LOG."""
    if not Path(path).exists():
        return None
    with open(path, "rb") as f:
        last = _last_line(f)
    return line_hash(last) if last else None


def verify_chain(lines: list[str]) -> tuple[int, int, str | None]:
    """(događaja, u lancu, greška). Stari događaji bez "prev" smiju biti samo prije prvog ulančanog."""
    total = chained = 0
    prev_line: str | None = None
    started = False
    for i, line in enumerate(lines, 1):
        if not line.strip():
            continue
        try:
            e = json.loads(line)
        except ValueError:
            if i == len(lines):                      # nedovršen zadnji red datoteke koja se piše
                break
            return total, chained, f"red {i} nije ispravan JSON"
        total += 1
        if "prev" in e:
            expected = line_hash(prev_line) if prev_line is not None else GENESIS
            if e["prev"] != expected:
                return total, chained, f"red {i}: lanac prekinut (prev ne odgovara prethodnom retku)"
            started = True
            chained += 1
        elif started:
            return total, chained, f"red {i}: događaj bez prev nakon početka lanca"
        prev_line = line
    return total, chained, None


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

    def event(self, kind: str, *, span_id: str | None = None, parent_id: str | None = None, **data: Any) -> dict:
        """Zapiši događaj. span_id i parent_id se mogu zadati izvana (hookovi: span sub-agenta); inače je span
        nov, a parent je otvoreni span ovog Tracera."""
        rec = {
            "ts": datetime.now(timezone.utc).isoformat(timespec="milliseconds"),
            "run_id": self.run_id,
            "span_id": span_id or new_id(),
            "parent_id": parent_id or (self._stack[-1] if self._stack else None),
            "kind": kind,
            **data,
        }
        with open(self.path, "a+b") as f:
            fcntl.flock(f, fcntl.LOCK_EX)
            try:
                last = _last_line(f)
                rec["prev"] = line_hash(last) if last else GENESIS
                f.seek(0, 2)
                f.write((json.dumps(rec, ensure_ascii=False, default=str) + "\n").encode("utf-8"))
                f.flush()
            finally:
                fcntl.flock(f, fcntl.LOCK_UN)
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
