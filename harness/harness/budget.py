"""Budžeti: najviše pokušaja, vremena i novca po koraku i po pokretanju."""

from __future__ import annotations

import time
from dataclasses import dataclass, field


class BudgetExceeded(RuntimeError):
    def __init__(self, kind: str, message: str) -> None:
        super().__init__(message)
        self.kind = kind  # "attempts" | "time" | "cost"


@dataclass
class Budget:
    max_attempts: int = 3
    max_seconds: float = 20 * 60
    max_cost_usd: float = 5.0
    attempts: int = 0
    cost_usd: float = 0.0
    _started: float = field(default_factory=time.monotonic)
    _clock: callable = field(default=time.monotonic, repr=False)

    def __post_init__(self) -> None:
        self._started = self._clock()

    @property
    def elapsed_s(self) -> float:
        return self._clock() - self._started

    def start_attempt(self) -> int:
        """Prije svakog pokušaja: provjeri sve granice pa uvećaj brojač."""
        if self.attempts >= self.max_attempts:
            raise BudgetExceeded("attempts", f"potrošeni pokušaji ({self.attempts}/{self.max_attempts})")
        self.check()
        self.attempts += 1
        return self.attempts

    def add_cost(self, usd: float) -> None:
        self.cost_usd += usd

    def check(self) -> None:
        if self.elapsed_s > self.max_seconds:
            raise BudgetExceeded("time", f"prekoračeno vrijeme ({self.elapsed_s:.0f}s > {self.max_seconds:.0f}s)")
        if self.cost_usd > self.max_cost_usd:
            raise BudgetExceeded("cost", f"prekoračena cijena (${self.cost_usd:.4f} > ${self.max_cost_usd:.2f})")
