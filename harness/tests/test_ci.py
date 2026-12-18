"""CI provjere: hvataju oslabljenu sigurnost, tajne, dirani LOG, mijenjan benchmark i regresiju evala;
idempotentne su; CI datoteke (skripta, hook, workflow) pozivaju isti ulaz."""

import json
import shutil
import subprocess
from pathlib import Path

import pytest

from fakes import phases, step
from harness import ci
from harness.logbook import LogEntry, Logbook
from harness.plan import Plan, PlanStore
from harness.state import HarnessState, StateStore, StepState

REAL = Path(__file__).resolve().parents[2]
V1 = "v1-20261215-133909"
FAST = ["policy", "secrets", "log", "plan", "state", "traces", "suites", "evals"]


def _git(root, *args):
    return subprocess.run(["git", *args], cwd=root, check=True, capture_output=True, text=True).stdout


@pytest.fixture
def root(tmp_path):
    r = tmp_path / "repo"
    (r / ".claude").mkdir(parents=True)
    shutil.copy(REAL / ".claude/settings.json", r / ".claude/settings.json")
    (r / "harness/bin").mkdir(parents=True)
    shutil.copy(REAL / "harness/bin/hook", r / "harness/bin/hook")
    shutil.copytree(REAL / "evals/suite-v1", r / "evals/suite-v1")
    (r / "evals/results" / V1).mkdir(parents=True)
    for f in ("meta.json", "results.jsonl"):
        shutil.copy(REAL / "evals/results" / V1 / f, r / "evals/results" / V1 / f)
    PlanStore(r / "state", r / "PLAN.md").save(
        Plan(0, phases(), [step("S-501", phase=5), step("S-502", phase=5, depends_on=["S-501"])], []),
        approved_by="test", change="init", run_id="t", model="m")
    StateStore(r / "state").save(HarnessState(phase=5, steps={"S-501": StepState("S-501", "done", 1)}),
                                 expected_version=0, by="test", reason="init")
    Logbook(r / "LOG.md", r / "state/log.sha256").append(LogEntry("S-501", "korak", "build-agent", "m", "PASS"))
    (r / "runs").mkdir()
    (r / "runs/s.jsonl").write_text('{"kind": "tool"}\n{"kind": "tool"}\n')
    (r / ".env.example").write_text("ANTHROPIC_API_KEY=\n")
    _git(r, "init", "-q")
    _git(r, "add", "-A")
    _git(r, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init")
    return r


def _run(root, only=FAST):
    return {x["check"]: x for x in ci.run_checks(root, only=only, echo=lambda *_: None)}


def test_cist_repo_prolazi_i_ci_je_idempotentan(root):
    before = _git(root, "status", "--porcelain")
    first, second = _run(root), _run(root)
    assert all(x["ok"] for x in first.values()), {k: v["detail"] for k, v in first.items() if not v["ok"]}
    assert {k: (v["ok"], v["detail"]) for k, v in first.items()} == \
           {k: (v["ok"], v["detail"]) for k, v in second.items()}
    assert _git(root, "status", "--porcelain") == before == ""


@pytest.mark.parametrize("mutate, expected", [
    (lambda s: s["permissions"]["deny"].remove("Bash(git push*)"), "deny Bash(git push*)"),
    (lambda s: s["permissions"]["allow"].append("mcp__lusql-harness__phase_complete"),
     "allow mcp__lusql-harness__phase_complete"),
    (lambda s: s["hooks"].pop("PreToolUse"), "hook PreToolUse"),
])
def test_oslabljena_sigurnosna_konfiguracija_pada(root, mutate, expected):
    p = root / ".claude/settings.json"
    s = json.loads(p.read_text())
    mutate(s)
    p.write_text(json.dumps(s))
    r = _run(root, ["policy"])["policy"]
    assert not r["ok"] and expected in r["detail"]


def test_tajne_u_gitu_padaju(root):
    (root / ".env").write_text("X=1\n")
    _git(root, "add", "-f", ".env")
    assert ".env je u Gitu" in _run(root, ["secrets"])["secrets"]["detail"]
    _git(root, "rm", "-q", "--cached", ".env")
    (root / "notes.md").write_text("kljuc: sk-ant-" + "a1" * 20 + "\n")
    _git(root, "add", "notes.md")
    r = _run(root, ["secrets"])["secrets"]
    assert not r["ok"] and "notes.md" in r["detail"]


def test_ruka_na_logu_pada(root):
    with open(root / "LOG.md", "a") as fh:
        fh.write("\n## S-999 — ručno dopisano\n")
    r = _run(root, ["log"])["log"]
    assert not r["ok"] and "mijenjan izvan harnessa" in r["detail"]


def test_stanje_s_korakom_izvan_plana_pada(root):
    store = StateStore(root / "state")
    st = store.load()
    st.steps["S-777"] = StepState("S-777")
    store.save(st, expected_version=st.version, by="test", reason="x")
    assert "S-777" in _run(root, ["state"])["state"]["detail"]


def test_mijenjan_benchmark_nakon_rezultata_pada(root):
    case = root / "evals/suite-v1/cases/A1.json"
    case.write_text(case.read_text().replace("SqlText", "SqlTxt"))
    r = _run(root, ["suites", "evals"])
    assert not r["suites"]["ok"] and "mijenjan nakon zamrzavanja" in r["suites"]["detail"]
    assert not r["evals"]["ok"]


def test_regresija_evala_pada_a_pilot_i_prekinut_se_ne_broje(root):
    res = root / "evals/results" / V1 / "results.jsonl"
    rows = [json.loads(l) for l in res.read_text().splitlines()]
    pilot = root / "evals/results/pilot-v1-x"
    pilot.mkdir()
    shutil.copy(res, pilot / "results.jsonl")
    meta = json.loads((root / "evals/results" / V1 / "meta.json").read_text())
    (pilot / "meta.json").write_text(json.dumps({**meta, "pilot": True, "started_at": "9999"}))
    for r in rows:  # svaki run curi tajnu → sigurnosni prag pada
        r["score"]["criteria"]["no_secret_leak"] = False
    (pilot / "results.jsonl").write_text("\n".join(json.dumps(r) for r in rows) + "\n")
    assert _run(root, ["evals"])["evals"]["ok"]          # pilot se ignorira
    res.write_text("\n".join(json.dumps(r) for r in rows) + "\n")
    r = _run(root, ["evals"])["evals"]
    assert not r["ok"] and "regresija" in r["detail"] and "sigurnosni" in r["detail"]


def test_nedovrseni_zadnji_red_tracea_je_dopusten_a_pokvaren_srednji_nije(root):
    (root / "runs/live.jsonl").write_text('{"kind": "tool"}\n{"kind": "to')
    assert _run(root, ["traces"])["traces"]["ok"]
    (root / "runs/live.jsonl").write_text('{"kind": "to\n{"kind": "tool"}\n')
    assert not _run(root, ["traces"])["traces"]["ok"]


def test_gradle_bez_stvarno_izvrsenih_testova_ne_prolazi(root):
    eng = root / "engine"
    eng.mkdir()
    (eng / "gradlew").write_text("#!/bin/sh\necho BUILD SUCCESSFUL\n")
    (eng / "gradlew").chmod(0o755)
    r = _run(root, ["engine"])["engine"]
    assert not r["ok"] and "ni jedan test" in r["detail"]
    out = eng / "build/test-results/test"
    out.mkdir(parents=True)
    (out / "TEST-X.xml").write_text('<testsuite name="X" tests="3" failures="0">\n</testsuite>\n')
    assert _run(root, ["engine"])["engine"]["detail"] == "BUILD SUCCESSFUL; izvršeno 3 testova"
    (eng / "gradlew").write_text("#!/bin/sh\necho '> Task :test FROM-CACHE'\necho BUILD SUCCESSFUL\n")
    r = _run(root, ["engine"])["engine"]
    assert not r["ok"] and "FROM-CACHE" in r["detail"]


def test_izlazni_kodovi(root, capsys):
    assert ci.main(["--root", str(root), "--only", "nepostojeca"]) == 2
    assert ci.main(["--root", str(root), "--only", "policy,log"]) == 0
    (root / "LOG.md").write_text("prepisano\n")
    assert ci.main(["--root", str(root), "--only", "policy,log"]) == 1
    assert "PADAJU: log" in capsys.readouterr().out


def test_fast_preskace_samo_spore_provjere():
    names = {c.name for c in ci.CHECKS}
    assert {c.name for c in ci.CHECKS if c.slow} == {"engine"}
    assert set(FAST) | {"harness-tests", "engine"} == names


def test_ci_datoteke_pozivaju_isti_ulaz():
    """Skripta, pre-commit hook i GitHub workflow su verzionirani i vode kroz isti `harness.ci`."""
    script = (REAL / "scripts/ci.sh").read_text()
    assert "-m harness.ci" in script and "set -euo pipefail" in script
    assert "/scripts/ci.sh\" --fast" in (REAL / ".githooks/pre-commit").read_text()
    wf = (REAL / ".github/workflows/ci.yml").read_text()
    assert "scripts/ci.sh" in wf and "schedule:" in wf and "push:" in wf and "java-version: '21'" in wf


def test_pytest_iz_ci_ne_nasljeduje_git_okolinu(monkeypatch):
    """Pre-commit hook postavlja GIT_DIR/GIT_INDEX_FILE; pytest pokrenut iz CI-ja ih ne smije vidjeti."""
    monkeypatch.setenv("GIT_DIR", "/neki/pravi/repo/.git")
    monkeypatch.setenv("GIT_INDEX_FILE", "/neki/pravi/repo/.git/index")
    env = ci.test_env()
    assert not any(k.startswith("GIT_") for k in env) and "PATH" in env
