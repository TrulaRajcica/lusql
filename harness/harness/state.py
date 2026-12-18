"""Trajno stanje harnessa: state.json s verzijom, checkpointima i odbijanjem zastarjelog stanja.

Pravila:
- svako spremanje je atomično (tmp datoteka + os.replace), pa prekid nikad ne ostavi pola datoteke;
- svako spremanje diže verziju i ostavlja checkpoint u state/checkpoints/;
- spremanje s krivom očekivanom verzijom se odbija (StaleStateError) — netko je u međuvremenu
  promijenio stanje i ne smijemo ga pregaziti;
- svaka verzija nosi provenance: tko je promijenio stanje i zašto.
"""

from __future__ import annotations

import json
import os
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path

STEP_STATUSES = {"pending", "in_progress", "done", "blocked"}


class StaleStateError(RuntimeError):
    pass


@dataclass
class StepState:
    id: str
    status: str = "pending"
    attempts: int = 0
    model: str | None = None
    last_error: str | None = None
    started_at: str | None = None        # početak prvog pokušaja (vremenski fix budžet)
    cost_usd: float = 0.0                # zbroj troška svih pokušaja (budžet koraka, max_cost_usd)

    def __post_init__(self) -> None:
        if self.status not in STEP_STATUSES:
            raise ValueError(f"nepoznat status koraka: {self.status}")


@dataclass
class HarnessState:
    version: int = 0
    phase: int = 0
    phase_status: str = "planning"
    current_step: str | None = None
    steps: dict[str, StepState] = field(default_factory=dict)
    total_cost_usd: float = 0.0
    overhead_counted_until: str | None = None   # planer/recenzent uračunati do ovog trenutka (ts tracea)
    tests_executed: int = 0           # zadnji zeleni gate: izvršeni testovi (broj ne smije pasti)
    tests_skipped: int = 0            # zadnji zeleni gate: preskočeni testovi (broj ne smije rasti)
    updated_at: str | None = None
    updated_by: str | None = None
    reason: str | None = None

    def to_json(self) -> dict:
        return asdict(self)

    @classmethod
    def from_json(cls, data: dict) -> "HarnessState":
        data = dict(data)
        data["steps"] = {k: StepState(**v) for k, v in data.get("steps", {}).items()}
        return cls(**data)


class StateStore:
    def __init__(self, state_dir: Path) -> None:
        self.dir = Path(state_dir)
        self.path = self.dir / "state.json"
        self.checkpoints = self.dir / "checkpoints"

    def exists(self) -> bool:
        return self.path.exists()

    def load(self) -> HarnessState:
        if not self.path.exists():
            return HarnessState()
        return HarnessState.from_json(json.loads(self.path.read_text(encoding="utf-8")))

    def save(self, state: HarnessState, *, expected_version: int, by: str, reason: str) -> HarnessState:
        on_disk = self.load().version
        if on_disk != expected_version:
            raise StaleStateError(
                f"stanje je zastarjelo: očekivana verzija {expected_version}, na disku {on_disk}"
            )
        state.version = expected_version + 1
        state.updated_at = datetime.now(timezone.utc).isoformat(timespec="seconds")
        state.updated_by = by
        state.reason = reason

        payload = json.dumps(state.to_json(), ensure_ascii=False, indent=2, sort_keys=True)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.checkpoints.mkdir(parents=True, exist_ok=True)
        _atomic_write(self.path, payload)
        _atomic_write(self.checkpoints / f"v{state.version:05d}.json", payload)
        return state

    def checkpoint_versions(self) -> list[int]:
        if not self.checkpoints.exists():
            return []
        return sorted(int(p.stem[1:]) for p in self.checkpoints.glob("v*.json"))

    def load_checkpoint(self, version: int) -> HarnessState:
        p = self.checkpoints / f"v{version:05d}.json"
        return HarnessState.from_json(json.loads(p.read_text(encoding="utf-8")))


def _atomic_write(path: Path, text: str) -> None:
    tmp = path.with_suffix(path.suffix + ".tmp")
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(text)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)
