"""Green gate: pokreće isključivo naredbe s bijele liste, s timeoutom, i vraća strukturirani rezultat."""

from __future__ import annotations

import subprocess
import time
from dataclasses import dataclass
from pathlib import Path

# Jedine naredbe koje gate smije pokrenuti. Ključ je ime koje koristi plan, vrijednost argv.
DEFAULT_COMMANDS: dict[str, list[str]] = {
    # cleanTest: testovi se UVIJEK stvarno izvrše — gate nikad ne prihvaća Gradleov UP-TO-DATE rezultat
    # koji je ostao od sub-agentovog pokretanja (dokaz mora biti harnessov, ne preuzet).
    "build": ["./gradlew", "cleanTest", "build", "--console=plain"],
    "test": ["./gradlew", "cleanTest", "test", "--console=plain"],
    # Jednokratno: generira ./gradlew u engine/ (treba settings.gradle.kts). Fiksna verzija Gradlea.
    "wrapper": ["gradle", "wrapper", "--gradle-version", "9.9.3", "--console=plain"],
}


class GateCommandNotAllowed(ValueError):
    pass


@dataclass
class GateResult:
    name: str
    passed: bool
    returncode: int | None
    duration_s: float
    output_tail: str
    timed_out: bool = False


class Gate:
    def __init__(self, cwd: Path, commands: dict[str, list[str]] | None = None,
                 timeout_s: float = 600, tail_chars: int = 4000) -> None:
        self.cwd = Path(cwd)
        self.commands = commands if commands is not None else DEFAULT_COMMANDS
        self.timeout_s = timeout_s
        self.tail_chars = tail_chars

    def run(self, name: str, extra_args: list[str] | None = None) -> GateResult:
        if name not in self.commands:
            raise GateCommandNotAllowed(f"naredba '{name}' nije na bijeloj listi gatea")
        extra = list(extra_args or [])
        # Dodatni argumenti smiju biti samo filtri testova, ne nove naredbe.
        for a in extra:
            if not (a == "--tests" or (not a.startswith("-") and all(c.isalnum() or c in "*._" for c in a))):
                raise GateCommandNotAllowed(f"nedopušten argument gatea: {a!r}")
        argv = self.commands[name] + extra
        t0 = time.monotonic()
        try:
            proc = subprocess.run(argv, cwd=self.cwd, capture_output=True, text=True, timeout=self.timeout_s)
        except OSError as e:          # npr. ./gradlew još ne postoji → crveno, ne pad
            return GateResult(name, False, None, round(time.monotonic() - t0, 3),
                              f"naredba se ne može pokrenuti: {type(e).__name__}: {e}")
        except subprocess.TimeoutExpired as e:
            out = (e.stdout or "") + (e.stderr or "") if isinstance(e.stdout, str) else ""
            return GateResult(name, False, None, round(time.monotonic() - t0, 3),
                              out[-self.tail_chars:], timed_out=True)
        out = proc.stdout + proc.stderr
        return GateResult(name, proc.returncode == 0, proc.returncode,
                          round(time.monotonic() - t0, 3), out[-self.tail_chars:])
