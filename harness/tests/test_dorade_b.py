"""Dorade nakon samoprocjene po rubrici: razvrstavanje neuspjeha gatea (ponovljivo / fatalno), stablo tracea
(run → sub-agent → događaji) i zaključane ovisnosti CI-ja."""

import json
import re
from pathlib import Path

import pytest

from fakes import phases, step
from harness import hooks
from harness.gate import Gate, GateResult, classify
from harness.state import StateStore
from harness.trace import agent_span_id, verify_chain
from harness.workflow import Workflow

REPO = Path(__file__).resolve().parents[2]


# --- razvrstavanje neuspjeha gatea --------------------------------------

@pytest.mark.parametrize("kw,expected", [
    (dict(passed=True, returncode=0, output="BUILD SUCCESSFUL"), None),
    (dict(passed=False, returncode=1, output="AggregatesTest > sum FAILED"), "test"),
    (dict(passed=False, returncode=1, output="error: cannot find symbol"), "test"),
    (dict(passed=False, returncode=None, output="", timed_out=True), "timeout"),
    (dict(passed=False, returncode=1, output="Unable to locate a Java Runtime."), "infra"),
    (dict(passed=False, returncode=1, output="Could not install Gradle distribution from 'https://…'"), "infra"),
    (dict(passed=False, returncode=1, output="java.io.IOException: No space left on device"), "infra"),
    (dict(passed=False, returncode=None, output="", not_started=True, project_tool=True), "test"),
    (dict(passed=False, returncode=None, output="", not_started=True, project_tool=False), "infra"),
])
def test_razvrstavanje_neuspjeha(kw, expected):
    assert classify(**kw) == expected


def test_gate_razvrstava_stvarne_procese(tmp_path):
    (tmp_path / "crveno.sh").write_text("echo 'TypeTest > accepts FAILED'; exit 1\n")
    (tmp_path / "disk.sh").write_text("echo 'No space left on device'; exit 1\n")
    g = Gate(tmp_path, commands={
        "test": ["sh", "crveno.sh"],
        "build": ["sh", "disk.sh"],
        "wrapper": ["nepostojeci-alat-lusql-xyz"],
        "lokalno": ["./nema-gradlewa"],
    })
    crveno, disk, alat, lokalno = (g.run(n) for n in ("test", "build", "wrapper", "lokalno"))
    assert crveno.failure_kind == "test" and crveno.retriable
    assert disk.failure_kind == "infra" and not disk.retriable
    assert alat.failure_kind == "infra" and not alat.retriable      # sistemski alat nedostaje = okolina
    assert lokalno.failure_kind == "test" and lokalno.retriable     # ./gradlew još ne postoji = posao koraka


class InfraGate:
    def __init__(self):
        self.calls = []

    def run(self, name, extra_args=None):
        self.calls.append(name)
        return GateResult(name, False, 1, 0.01, "Unable to locate a Java Runtime.", failure_kind="infra")


def _workflow(project, gate):
    s = step("S-001", max_attempts=3)
    for f in s["files"]:
        (project / f).parent.mkdir(parents=True, exist_ok=True)
        (project / f).touch()
    w = Workflow(project, gate=gate)
    w.plan_save(phases(), [s], "prvi plan", "claude-opus-5-5")
    return w


def test_infra_greska_odmah_blokira_bez_novih_pokusaja(project):
    w = _workflow(project, InfraGate())
    w.step_start("S-001")
    r = w.step_finish("S-001", "napravljeno", ["engine/S-001.txt"])
    assert r["status"] == "blocked" and r["stop"] and r["failure_kind"] == "infra" and r["retriable"] is False
    st = StateStore(project / "state").load().steps["S-001"]
    assert st.status == "blocked" and st.attempts == 1                # budžet od 3 pokušaja nije potrošen
    assert "infrastrukturna greška" in st.last_error
    assert "BLOCKED" in (project / "LOG.md").read_text()


def test_crveni_test_je_ponovljiv(project):
    from conftest import FakeGate
    w = _workflow(project, FakeGate([False]))
    w.step_start("S-001")
    r = w.step_finish("S-001", "napravljeno", ["engine/S-001.txt"])
    assert r["status"] == "in_progress" and r["retriable"] is True and r["failure_kind"] == "test"
    assert r["attempts_left"] == 2


# --- stablo tracea: run → sub-agent → njegovi događaji -------------------

def test_dogadaji_sub_agenta_kace_se_pod_njegov_span(project, monkeypatch):
    monkeypatch.setenv("CLAUDE_PROJECT_DIR", str(project))
    sub = {"session_id": "sess", "agent_id": "a1", "agent_type": "storage-agent", "cwd": "/"}
    hooks.handle("SubagentStart", dict(sub))
    hooks.handle("PreToolUse", dict(sub, tool_name="Read", tool_input={"file_path": "engine/A.java"}))
    hooks.handle("PostToolUse", dict(sub, tool_name="Read", tool_input={"file_path": "engine/A.java"},
                                     tool_response={"success": True}))
    hooks.handle("PreToolUse", {"session_id": "sess", "tool_name": "Read", "cwd": "/",
                                "tool_input": {"file_path": "PLAN.md"}})          # glavna sesija
    lines = (project / "runs" / "sess.jsonl").read_text().splitlines()
    recs = [json.loads(x) for x in lines]
    start = next(r for r in recs if r["kind"] == "subagent.start")
    span = agent_span_id("sess", "a1")
    assert start["span_id"] == span and start["parent_id"] is None
    children = [r for r in recs if r.get("agent_id") == "a1" and r["kind"] != "subagent.start"]
    assert len(children) == 2 and all(r["parent_id"] == span for r in children)
    main = [r for r in recs if not r.get("agent_id")]
    assert main and all(r["parent_id"] is None for r in main)
    assert verify_chain(lines)[2] is None                                   # hash lanac i dalje vrijedi


def test_razliciti_sub_agenti_imaju_razlicite_spanove():
    assert agent_span_id("s", "a1") != agent_span_id("s", "a2") != agent_span_id("t", "a1")
    assert agent_span_id("s", "a1") == agent_span_id("s", "a1")


# --- zaključane ovisnosti -------------------------------------------------

def _lock_entries():
    """Zahtjevi iz lock datoteke: ime -> (verzija, broj hasheva). Nastavci retka (\\) se spajaju."""
    text = (REPO / "harness" / "requirements.lock").read_text()
    logical = re.sub(r"\\\n\s*", " ", text)
    out = {}
    for line in logical.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        m = re.fullmatch(r"([A-Za-z0-9_.-]+)==(\S+)((?:\s+--hash=sha256:[0-9a-f]{64})*)\s*", line)
        assert m, f"nezaključan ili neispravan redak: {line[:80]}"
        out[m.group(1).lower().replace("_", "-")] = (m.group(2), m.group(3).count("--hash="))
    return out


def test_lock_datoteka_pokriva_sve_ovisnosti_harnessa():
    pinned = _lock_entries()
    import tomllib
    project = tomllib.loads((REPO / "harness" / "pyproject.toml").read_text())["project"]
    specs = project["dependencies"] + [d for ds in project["optional-dependencies"].values() for d in ds]
    deps = [re.match(r"[A-Za-z0-9_.-]+", s).group(0) for s in specs]   # build-system (setuptools) nije runtime
    assert deps and all(d.lower() in pinned for d in deps), (deps, sorted(pinned))


def test_svaki_paket_u_locku_ima_hash():
    pinned = _lock_entries()
    assert len(pinned) >= 30
    assert [n for n, (_, hashes) in pinned.items() if hashes == 0] == []


def test_ci_instalira_iz_lock_datoteke():
    ci = (REPO / "scripts" / "ci.sh").read_text()
    assert "--require-hashes -r" in ci and "requirements.lock" in ci and "--no-deps -e" in ci


def test_akcije_su_vezane_na_commit_sha():
    uses = re.findall(r"uses:\s*(\S+)", (REPO / ".github" / "workflows" / "ci.yml").read_text())
    assert uses and all(re.fullmatch(r"[\w.-]+/[\w.-]+@[0-9a-f]{40}", u) for u in uses), uses
