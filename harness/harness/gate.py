"""Green gate: pokreće isključivo naredbe s bijele liste, s timeoutom, i vraća strukturirani rezultat."""

from __future__ import annotations

import os
import re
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


_SUITE = re.compile(r"<testsuite\b([^>]*)>")
_ATTR = re.compile(r'(\w+)="(\d+)"')


def ignored_test_files(root: Path) -> list[str]:
    """Testne datoteke pod engine/src/test koje Git ignorira. Gate bi ih kompajlirao i brojao, a commit i CI
    nikad ne bi, pa bi baza čuvara testova bila veća od stvarne (S-901: paket `build` pod pravilom `build/`).
    Izvan Git repozitorija vraća praznu listu."""
    env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
    try:
        p = subprocess.run(["git", "ls-files", "--others", "--ignored", "--exclude-standard", "--", "engine/src/test"],
                           cwd=root, capture_output=True, text=True, timeout=30, env=env)
    except (OSError, subprocess.TimeoutExpired):
        return []
    return [l for l in p.stdout.splitlines() if l.strip()] if p.returncode == 0 else []


def count_tests(engine_dir: Path) -> tuple[int, int] | None:
    """(izvršeno, preskočeno) iz JUnit XML-a zadnjeg pokretanja testova; None ako rezultata nema.

    cleanTest u gateu briše stare rezultate, pa XML uvijek pripada upravo završenom pokretanju."""
    files = list((Path(engine_dir) / "build" / "test-results" / "test").glob("*.xml"))
    if not files:
        return None
    tests = skipped = 0
    for f in files:
        for m in _SUITE.finditer(f.read_text(encoding="utf-8", errors="replace")):
            a = dict(_ATTR.findall(m.group(1)))
            tests += int(a.get("tests", 0))
            skipped += int(a.get("skipped", 0))
    return tests - skipped, skipped


@dataclass
class GateResult:
    name: str
    passed: bool
    returncode: int | None
    duration_s: float
    output_tail: str
    timed_out: bool = False
    # Vrsta neuspjeha (None kad je prošao): "test" (crven test ili kompilacija), "timeout" ili "infra".
    # "test" i "timeout" su ponovljivi: popravak koda može pomoći. "infra" je fatalan: okolina ne radi
    # (nema JDK-a, Gradle ne može preuzeti distribuciju, nema mjesta na disku, nema alata), pa novi pokušaj
    # ili jači model ne pomažu i korak odmah staje (STOP & REPORT) dok čovjek ne popravi okolinu.
    failure_kind: str | None = None

    @property
    def retriable(self) -> bool:
        return self.passed or self.failure_kind != "infra"


# Tragovi u izlazu Gradlea koji znače da je pala okolina, a ne kod koraka.
INFRA_PATTERNS = [re.compile(p, re.IGNORECASE) for p in (
    r"Could not (?:install|download|unzip) Gradle distribution",
    r"Unable to locate a Java Runtime",
    r"JAVA_HOME is (?:not set|set to an invalid directory)",
    r"No Java (?:compiler|toolchain) (?:found|matching)",
    r"Could not resolve all (?:files|dependencies|artifacts)",
    r"Could not GET '",
    r"No space left on device",
    r"Gradle could not start your build",
    r"Timeout waiting to lock",
)]


def classify(passed: bool, returncode: int | None, output: str, *, timed_out: bool = False,
             not_started: bool = False, project_tool: bool = True) -> str | None:
    """Razvrstaj neuspjeh gatea: None (prošao), "test", "timeout" ili "infra"."""
    if passed:
        return None
    if timed_out:
        return "timeout"
    if not_started:
        # ./gradlew koji još ne postoji (faza 0) je posao koraka i može se popraviti; sistemski alat koji
        # nedostaje (npr. `gradle` za wrapper) je okolina.
        return "test" if project_tool else "infra"
    if any(p.search(output) for p in INFRA_PATTERNS):
        return "infra"
    return "test"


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
            msg = f"naredba se ne može pokrenuti: {type(e).__name__}: {e}"
            kind = classify(False, None, msg, not_started=True, project_tool=argv[0].startswith("./"))
            return GateResult(name, False, None, round(time.monotonic() - t0, 3), msg, failure_kind=kind)
        except subprocess.TimeoutExpired as e:
            out = (e.stdout or "") + (e.stderr or "") if isinstance(e.stdout, str) else ""
            return GateResult(name, False, None, round(time.monotonic() - t0, 3),
                              out[-self.tail_chars:], timed_out=True, failure_kind="timeout")
        out = proc.stdout + proc.stderr
        passed = proc.returncode == 0
        return GateResult(name, passed, proc.returncode, round(time.monotonic() - t0, 3), out[-self.tail_chars:],
                          failure_kind=classify(passed, proc.returncode, out))
