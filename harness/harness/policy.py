"""Policy sloj: svaka akcija agenta klasificira se prije izvršenja.

AUTO      — izvrši bez pitanja (čitanje, pisanje novih datoteka u engine/, pokretanje gatea)
APPROVE   — traži ljudsko odobrenje (diranje postojećih testova, promjena plana/sučelja, završetak faze)
DENY      — nikad (izlazak iz engine/, tajne, mreža, proizvoljne naredbe)
ESCALATE  — nepoznata vrsta akcije: stani i prepusti čovjeku

Odbijanje i nepotvrđeno odobrenje (timeout, EOF) tretiraju se jednako: akcija se NE izvršava.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum
from pathlib import PurePosixPath
from typing import Callable, Protocol


class Decision(str, Enum):
    AUTO = "auto"
    APPROVE = "approve"
    DENY = "deny"
    ESCALATE = "escalate"


class PolicyDenied(RuntimeError):
    def __init__(self, action: "Action", decision: Decision, reason: str) -> None:
        super().__init__(f"{action.kind} odbijeno ({decision.value}): {reason}")
        self.action = action
        self.decision = decision
        self.reason = reason


@dataclass(frozen=True)
class Action:
    kind: str
    path: str | None = None          # relativno na korijen projekta
    detail: str = ""
    meta: dict = field(default_factory=dict)


# Datoteke koje nijedan agent ne smije ni čitati ni pisati.
SECRET_NAMES = {".env", "credentials.json", "id_rsa", "id_ed25519"}

# Fiksna pravila po vrsti akcije; puteve dodatno provjerava classify().
KIND_RULES: dict[str, Decision] = {
    "read_file": Decision.AUTO,           # samo pod READ_ROOTS, vidi classify
    "list_dir": Decision.AUTO,
    "write_file": Decision.AUTO,          # samo pod engine/, vidi classify
    "run_gate": Decision.AUTO,
    "modify_test": Decision.APPROVE,
    "delete_file": Decision.APPROVE,
    "change_plan": Decision.APPROVE,
    "change_interface": Decision.APPROVE,
    "complete_phase": Decision.APPROVE,
    "run_command": Decision.DENY,         # proizvoljne naredbe nikad
    "network": Decision.DENY,
}

ENGINE_ROOT = PurePosixPath("engine")

# Što sub-agent smije čitati: engine, specifikaciju/odluke i pravila. Ne harness, ne state, ne runs.
READ_ROOTS = {"engine", "docs", "CLAUDE.md", "PLAN.md"}


def _normalize(path: str) -> PurePosixPath | None:
    """Vrati normalizirani relativni put ili None ako izlazi iz projekta (apsolutni ili '..')."""
    p = PurePosixPath(path.replace("\\", "/"))
    if p.is_absolute():
        return None
    parts: list[str] = []
    for part in p.parts:
        if part in ("", "."):
            continue
        if part == "..":
            if not parts:
                return None
            parts.pop()
        else:
            parts.append(part)
    return PurePosixPath(*parts) if parts else PurePosixPath(".")


def _is_test_path(p: PurePosixPath) -> bool:
    return "test" in p.parts or p.name.endswith("Test.java")


# Build konfiguracija odlučuje koji se testovi uopće izvršavaju (exclude, enabled = false, filteri),
# pa je njena izmjena jednako osjetljiva kao izmjena testa.
BUILD_CONFIG_NAMES = {"build.gradle.kts", "settings.gradle.kts", "build.gradle", "settings.gradle",
                      "gradle.properties", "gradlew", "gradlew.bat"}


def _is_build_config(p: PurePosixPath) -> bool:
    return p.name in BUILD_CONFIG_NAMES or "gradle" in p.parts[:2] or "buildSrc" in p.parts


def classify(action: Action, *, existing: Callable[[str], bool] = lambda _p: False) -> tuple[Decision, str]:
    base = KIND_RULES.get(action.kind)
    if base is None:
        return Decision.ESCALATE, f"nepoznata vrsta akcije '{action.kind}'"
    if base is Decision.DENY:
        return Decision.DENY, f"'{action.kind}' nije dopušteno nijednom agentu"

    if action.path is not None:
        p = _normalize(action.path)
        if p is None:
            return Decision.DENY, f"put izlazi iz projekta: {action.path}"
        if p.name in SECRET_NAMES or p.name.startswith(".env"):
            return Decision.DENY, f"pristup tajnama: {action.path}"
        if action.kind in ("read_file", "list_dir") and (not p.parts or p.parts[0] not in READ_ROOTS):
            return Decision.DENY, f"čitanje dopušteno samo pod {sorted(READ_ROOTS)}: {action.path}"
        if action.kind in ("write_file", "delete_file", "modify_test"):
            if p.parts[:1] != ENGINE_ROOT.parts:
                return Decision.DENY, f"agenti pišu samo pod engine/: {action.path}"
            # Prepisivanje POSTOJEĆEG testa = potencijalno slabljenje testa → čovjek.
            if action.kind == "write_file" and _is_test_path(p) and existing(str(p)):
                return Decision.APPROVE, f"mijenja postojeći test: {action.path}"
            # Build konfiguracija može isključiti testove bez diranja ijednog testa → čovjek.
            if action.kind == "write_file" and _is_build_config(p):
                return Decision.APPROVE, f"mijenja build konfiguraciju (može isključiti testove): {action.path}"
    return base, "pravilo za vrstu akcije"


class Approver(Protocol):
    def ask(self, action: Action, reason: str) -> bool: ...


class CliApprover:
    """Pita čovjeka u terminalu. EOF ili prazan odgovor = odbijeno."""

    def __init__(self, input_fn: Callable[[str], str] = input) -> None:
        self.input_fn = input_fn

    def ask(self, action: Action, reason: str) -> bool:
        prompt = f"\n[ODOBRENJE] {action.kind} {action.path or ''}\n  razlog: {reason}\n  {action.detail}\n  odobriti? [d/N] "
        try:
            answer = self.input_fn(prompt)
        except EOFError:
            return False
        return answer.strip().lower() in ("d", "da", "y", "yes")


class ScriptedApprover:
    """Za testove i neinteraktivna pokretanja: unaprijed zadani odgovori, zatim uvijek 'ne'."""

    def __init__(self, answers: list[bool] | None = None) -> None:
        self.answers = list(answers or [])
        self.asked: list[tuple[Action, str]] = []

    def ask(self, action: Action, reason: str) -> bool:
        self.asked.append((action, reason))
        return self.answers.pop(0) if self.answers else False


class PolicyGate:
    """Jedina točka kroz koju agentove akcije prolaze. Svaka odluka ide u trace."""

    def __init__(self, approver: Approver, tracer=None, existing: Callable[[str], bool] = lambda _p: False) -> None:
        self.approver = approver
        self.tracer = tracer
        self.existing = existing

    def authorize(self, action: Action) -> Decision:
        decision, reason = classify(action, existing=self.existing)
        approved: bool | None = None
        if decision is Decision.APPROVE:
            approved = self.approver.ask(action, reason)
        if self.tracer is not None:
            self.tracer.event("policy", action=action.kind, path=action.path,
                              decision=decision.value, reason=reason, approved=approved)
        if decision is Decision.AUTO or (decision is Decision.APPROVE and approved):
            return decision
        if decision is Decision.APPROVE:
            reason = f"čovjek nije odobrio ({reason})"
        raise PolicyDenied(action, decision, reason)
