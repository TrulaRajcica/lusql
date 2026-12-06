"""LOG.md — append-only dnevnik gradnje.

Hash cijelog sadržaja nakon svakog upisa čuva se u state/log.sha256. Prije sljedećeg upisa
provjerava se da LOG.md nije mijenjan izvana; ako jest, upis se odbija (LogTamperedError).
Tako je naknadno prepravljanje dnevnika vidljivo, a ne tiho.
"""

from __future__ import annotations

import hashlib
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

HEADER = "# LOG.md — dnevnik gradnje lusql\n\nAppend-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.\n"


class LogTamperedError(RuntimeError):
    pass


@dataclass
class LogEntry:
    step_id: str
    title: str
    agent: str
    model: str
    outcome: str                    # "PASS" | "BLOCKED" | "INFO"
    test_command: str = ""
    test_result: str = ""
    attempts: int = 0
    files: list[str] = field(default_factory=list)
    cost_usd: float = 0.0
    notes: str = ""
    run_id: str = ""

    def render(self, date: str) -> str:
        lines = [
            f"\n## {self.step_id} — {self.title}   ({date})",
            f"- **ishod:** {self.outcome}",
            f"- **agent / model:** {self.agent} / {self.model}",
            f"- **promijenjeno:** {', '.join(self.files) if self.files else '—'}",
            f"- **test:** `{self.test_command}` → {self.test_result}" if self.test_command else "- **test:** —",
            f"- **pokušaji:** {self.attempts}",
            f"- **cijena:** ${self.cost_usd:.4f}",
            f"- **run:** {self.run_id or '—'}",
        ]
        if self.notes:
            lines.append(f"- **bilješke:** {self.notes}")
        return "\n".join(lines) + "\n"


class Logbook:
    def __init__(self, log_path: Path, hash_path: Path) -> None:
        self.path = Path(log_path)
        self.hash_path = Path(hash_path)

    @staticmethod
    def _digest(text: str) -> str:
        return hashlib.sha256(text.encode("utf-8")).hexdigest()

    def verify(self) -> None:
        if not self.path.exists():
            if self.hash_path.exists():
                raise LogTamperedError("LOG.md je obrisan, a hash postoji")
            return
        if not self.hash_path.exists():
            raise LogTamperedError("LOG.md postoji bez zapisanog hasha — nije ga napisao harness")
        if self._digest(self.path.read_text(encoding="utf-8")) != self.hash_path.read_text().strip():
            raise LogTamperedError("LOG.md je mijenjan izvan harnessa")

    def append(self, entry: LogEntry, *, now: datetime | None = None) -> None:
        self.verify()
        current = self.path.read_text(encoding="utf-8") if self.path.exists() else HEADER
        date = (now or datetime.now(timezone.utc)).strftime("%Y-%m-%d %H:%M UTC")
        new = current + entry.render(date)
        self.path.write_text(new, encoding="utf-8")
        self.hash_path.parent.mkdir(parents=True, exist_ok=True)
        self.hash_path.write_text(self._digest(new) + "\n")
