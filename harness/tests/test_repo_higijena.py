"""Higijena repozitorija nakon incidenta s venvom (2026-12-18): simbolička veza harness/.venv iz worktreeja
ušla je u commit jer je pravilo `.venv/` hvatalo samo direktorije. Spajanje je zatim u glavnoj kopiji
zamijenilo pravi venv vezom na samu sebe, pa su se hookovi zatvorili (G5) i blokirali sve sesije."""

import os
import subprocess
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]


def _git(*args: str) -> str:
    env = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
    return subprocess.run(["git", *args], cwd=REPO, capture_output=True, text=True, check=True, env=env).stdout


def test_nijedan_venv_nije_u_gitu():
    tracked = _git("ls-files").splitlines()
    assert [p for p in tracked if ".venv" in Path(p).parts] == []


def test_gitignore_hvata_venv_i_kao_simbolicku_vezu():
    # bez kose crte na kraju: pravilo vrijedi za direktorij, datoteku i simboličku vezu
    out = _git("check-ignore", "--no-index", "-v", "harness/.venv")
    assert ".venv" in out and not out.split("\t")[0].endswith(".venv/")
