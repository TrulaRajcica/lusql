"""Čuvar testova nakon S-901: testovi u datotekama koje Git ignorira ruše gate, a nižu bazu odobrava samo
čovjek alatom `python -m harness.recover --accept-tests "razlog"` (nije MCP alat, agent ga ne može zvati)."""

import subprocess

import pytest

from fakes import phases, step
from harness import recover
from harness.gate import GateResult, ignored_test_files
from harness.state import StateStore
from harness.workflow import Workflow

IGNORED = "engine/src/test/java/com/algebra/lusql/build/T.java"
VISIBLE = "engine/src/test/java/com/algebra/lusql/wrapper/T.java"


def git(root, *args):
    subprocess.run(["git", "-C", str(root), *args], check=True, capture_output=True)


class XmlGate:
    """Gate koji ostavlja JUnit XML s zadanim brojem testova, kao pravi `cleanTest build`."""

    def __init__(self, root, tests, ok=True):
        self.root, self.tests, self.ok, self.calls = root, tests, ok, 0

    def run(self, name, extra_args=None):
        self.calls += 1
        d = self.root / "engine" / "build" / "test-results" / "test"
        d.mkdir(parents=True, exist_ok=True)
        (d / "TEST-x.xml").write_text(f'<testsuite name="x" tests="{self.tests}" skipped="0" failures="0">')
        return GateResult(name, self.ok, 0 if self.ok else 1, 0.01, "BUILD SUCCESSFUL" if self.ok else "FAILED")


@pytest.fixture
def repo(project):
    """Git repozitorij s pravilom `build/` kao u engine/.gitignore i korakom S-001 gotovim uz 10 testova."""
    (project / "engine").mkdir(exist_ok=True)
    (project / "engine" / ".gitignore").write_text("build/\n")
    for s in ("S-001", "S-002"):
        (project / f"engine/{s}.txt").touch()
    gate = XmlGate(project, 10)
    w = Workflow(project, gate=gate)
    w.plan_save(phases(), [step("S-001"), step("S-002")], "prvi plan", "claude-opus-5-5")
    w.step_start("S-001")
    assert w.step_finish("S-001", "gotovo", ["engine/S-001.txt"])["status"] == "done"
    git(project, "init", "-q")
    git(project, "add", "-A")
    git(project, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-qm", "init")
    assert StateStore(project / "state").load().tests_executed == 10
    return project


def touch(root, rel):
    (root / rel).parent.mkdir(parents=True, exist_ok=True)
    (root / rel).write_text("class T {}\n")


def test_ignorirane_testne_datoteke_se_prepoznaju(repo):
    touch(repo, IGNORED)
    touch(repo, VISIBLE)
    assert ignored_test_files(repo) == [IGNORED]
    assert ignored_test_files(repo / "engine" / "nema") == []           # izvan repozitorija: ništa


def test_gate_je_crven_dok_postoji_ignoriran_test(repo):
    touch(repo, IGNORED)
    w = Workflow(repo, gate=XmlGate(repo, 13))
    w.step_start("S-002")
    r = w.step_finish("S-002", "gotovo", ["engine/S-002.txt"])
    assert r["status"] == "in_progress" and r["retriable"]
    st = StateStore(repo / "state").load()
    assert "Git ignorira" in st.steps["S-002"].last_error and st.tests_executed == 10   # baza nije porasla na 13


def test_covjek_spusta_bazu_na_izmjereni_broj(repo):
    gate = XmlGate(repo, 7)
    seen = []
    res = recover.accept_tests(repo, "obrisana ignorirana kopija testa", gate=gate,
                               confirm=lambda old, new: seen.append((old, new)) or True)
    assert res == {"changed": True, "old": (10, 0), "new": (7, 0)} and gate.calls == 1
    assert seen == [((10, 0), (7, 0))]
    assert StateStore(repo / "state").load().tests_executed == 7
    log = (repo / "LOG.md").read_text()
    assert "Čuvar testova: baza spuštena uz ljudsku odluku" in log and "10 → 7" in log
    assert [f for f in recover.diagnose(repo) if f.severity != "info"] == []    # memorija ostaje zdrava


@pytest.mark.parametrize("prep,gate_kw,why", [
    (lambda r: None, {"ok": False}, "nije zelen"),
    (lambda r: touch(r, IGNORED), {}, "Git ignorira"),
    (lambda r: Workflow(r, gate=XmlGate(r, 10)).step_start("S-002"), {}, "u tijeku"),
])
def test_spustanje_baze_odbija_se_bez_uvjeta(repo, prep, gate_kw, why):
    prep(repo)
    with pytest.raises(recover.RecoveryRefused, match=why):
        recover.accept_tests(repo, "razlog", gate=XmlGate(repo, 7, **gate_kw))
    assert StateStore(repo / "state").load().tests_executed == 10


def test_bez_razloga_ili_bez_potvrde_nista_se_ne_mijenja(repo):
    with pytest.raises(recover.RecoveryRefused, match="razlog"):
        recover.accept_tests(repo, "  ", gate=XmlGate(repo, 7))
    res = recover.accept_tests(repo, "razlog", gate=XmlGate(repo, 7), confirm=lambda o, n: False)
    assert res["changed"] is False and res["refused"]
    assert StateStore(repo / "state").load().tests_executed == 10
    assert "baza spuštena" not in (repo / "LOG.md").read_text()


def test_bez_pada_nema_sto_odobriti(repo):
    res = recover.accept_tests(repo, "razlog", gate=XmlGate(repo, 12))
    assert res == {"changed": False, "old": (10, 0), "new": (12, 0)}


def test_cli_trazi_potvrdu_i_eof_znaci_ne(repo, monkeypatch):
    monkeypatch.setattr(recover, "Gate", lambda *a, **k: XmlGate(repo, 7))

    def eof(_p):
        raise EOFError
    assert recover.main(["--root", str(repo), "--accept-tests", "razlog"], input_fn=eof) == 2
    assert StateStore(repo / "state").load().tests_executed == 10
    assert recover.main(["--root", str(repo), "--accept-tests", "razlog"], input_fn=lambda _p: "d") == 0
    assert StateStore(repo / "state").load().tests_executed == 7


def test_cuvar_nije_mcp_alat():
    from harness import mcp_server
    names = {n for n in dir(mcp_server) if "accept" in n.lower() or "baseline" in n.lower()}
    assert names == set()
