"""Oporavak trajne memorije: dijagnoza ne mijenja ništa, popravak ide iz checkpointa/Gita uz kopiju i LOG upis."""

import json
import subprocess
from datetime import datetime, timezone

import pytest

from conftest import FakeGate
from fakes import phases, step
from harness import recover
from harness.logbook import Logbook
from harness.state import StateStore
from harness.workflow import Workflow

NOW = datetime(2026, 12, 15, 20, 0, tzinfo=timezone.utc)


def git(root, *args):
    subprocess.run(["git", "-C", str(root), *args], check=True, capture_output=True)


@pytest.fixture
def repo(project):
    """Pravo stanje koje piše Workflow: plan, korak S-001 gotov, S-002 u tijeku; sve commitano u Git."""
    for s in ("S-001", "S-002"):
        (project / "engine").mkdir(exist_ok=True)
        (project / f"engine/{s}.txt").touch()
    w = Workflow(project, gate=FakeGate([True]))
    w.plan_save(phases(), [step("S-001"), step("S-002", depends_on=["S-001"])], "prvi plan", "claude-opus-5-5")
    w.step_start("S-001")
    w.step_finish("S-001", "gotovo", ["engine/S-001.txt"])
    w.step_start("S-002")                                    # prekinut usred rada
    git(project, "init", "-q")
    git(project, "add", "-A")
    git(project, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-qm", "init")
    return project


def codes(findings):
    return {f.code: f for f in findings}


def snapshot(root):
    return {p.relative_to(root).as_posix(): p.read_bytes() for p in root.rglob("*")
            if p.is_file() and ".git" not in p.parts}


def test_zdravo_stanje_i_prekinut_korak_nije_steta(repo):
    f = codes(recover.diagnose(repo))
    assert set(f) == {"step_interrupted"}
    assert f["step_interrupted"].severity == "info" and "/lusql-step S-002" in f["step_interrupted"].message
    assert recover.main(["--root", str(repo)]) == 0


def test_dijagnoza_nista_ne_mijenja(repo):
    (repo / "state" / "state.json").write_text("{pola", encoding="utf-8")
    before = snapshot(repo)
    assert recover.main(["--root", str(repo)]) == 1
    assert snapshot(repo) == before


def test_pokvaren_state_se_vraca_iz_checkpointa(repo):
    store = StateStore(repo / "state")
    good = store.load()
    (repo / "state" / "state.json").write_text('{"version": 7, "ste', encoding="utf-8")
    f = codes(recover.diagnose(repo))
    assert f["state_invalid"].action == "restore_state_from_checkpoint"
    res = recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert store.load() == good
    assert (repo / res["backup"] / "state" / "state.json").read_text() == '{"version": 7, "ste'   # dokaz sačuvan
    assert "## OPORAVAK — Oporavak trajne memorije" in (repo / "LOG.md").read_text()
    Logbook(repo / "LOG.md", repo / "state" / "log.sha256").verify()                          # upis kroz harness
    assert set(codes(recover.diagnose(repo))) == {"step_interrupted"}


def test_rucno_mijenjano_stanje_se_otkriva_i_vraca(repo):
    p = repo / "state" / "state.json"
    data = json.loads(p.read_text())
    data["steps"]["S-002"]["status"] = "done"                # "netko" proglasi korak gotovim mimo gatea
    p.write_text(json.dumps(data, ensure_ascii=False, indent=2, sort_keys=True))
    f = codes(recover.diagnose(repo))
    assert f["state_mismatch"].severity == "error" and f["state_mismatch"].action == "restore_state_from_checkpoint"
    recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert StateStore(repo / "state").load().steps["S-002"].status == "in_progress"


def test_prekid_izmedu_stanja_i_checkpointa(repo):
    store = StateStore(repo / "state")
    v = store.load().version
    (store.checkpoints / f"v{v:05d}.json").unlink()          # state.json zapisan, checkpoint nije stigao
    f = codes(recover.diagnose(repo))
    assert f["checkpoint_missing"].action == "write_missing_checkpoint"
    recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert store.checkpoint_versions()[-1] == v
    assert set(codes(recover.diagnose(repo))) == {"step_interrupted"}


def test_ostatak_tmp_datoteke_se_brise(repo):
    (repo / "state" / "state.json.tmp").write_text("{pola")
    f = codes(recover.diagnose(repo))
    assert f["tmp_leftover"].detail["files"] == ["state/state.json.tmp"]
    recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert not (repo / "state" / "state.json.tmp").exists()


def test_log_mijenjan_nakon_zadnjeg_upisa_vraca_se_iz_gita(repo):
    p = repo / "LOG.md"
    p.write_text(p.read_text().replace("PASS", "PASS (ručno uljepšano)"))
    f = codes(recover.diagnose(repo))
    assert f["log_tampered"].action == "restore_log_from_git"
    recover.apply(repo, recover.diagnose(repo), now=NOW)
    text = p.read_text()
    assert "ručno uljepšano" not in text and "## OPORAVAK" in text


def test_log_bez_poznate_ispravne_verzije_je_ljudska_odluka(repo):
    w = Workflow(repo, gate=FakeGate([True]))
    w.log_note("bilješka nakon commita", "x")                # LOG se legitimno promijenio nakon HEAD-a
    p = repo / "LOG.md"
    p.write_text(p.read_text() + "\nlažni redak\n")
    f = codes(recover.diagnose(repo))
    assert f["log_tampered"].action is None and f["log_tampered"].severity == "error"
    before = snapshot(repo)
    with pytest.raises(recover.RecoveryRefused):
        recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert recover.main(["--root", str(repo), "--apply", "--yes"]) == 2
    assert snapshot(repo) == before


def test_plan_md_i_plan_json(repo):
    (repo / "PLAN.md").write_text("# moj plan\n")
    (repo / "state" / "plan.json").write_text("{")
    f = codes(recover.diagnose(repo))
    assert f["plan_invalid"].action == "restore_plan_from_git"
    assert f["plan_md_stale"].action == "regenerate_plan_md"
    res = recover.apply(repo, recover.diagnose(repo), now=NOW)
    assert res["actions"][0].startswith("state/plan.json vraćen") and res["actions"][-1].startswith("PLAN.md")
    assert set(codes(recover.diagnose(repo))) == {"step_interrupted"}


def test_potvrda_cuvara_i_eof_znaci_ne(repo):
    (repo / "state" / "state.json").write_text("{")
    before = snapshot(repo)
    assert recover.main(["--root", str(repo), "--apply"], input_fn=lambda _p: "n") == 2
    def eof(_p):
        raise EOFError
    assert recover.main(["--root", str(repo), "--apply"], input_fn=eof) == 2
    assert snapshot(repo) == before
    assert recover.main(["--root", str(repo), "--apply"], input_fn=lambda _p: "d") == 0


def test_nov_projekt_bez_stanja(tmp_path):
    (tmp_path / "state").mkdir()
    assert recover.diagnose(tmp_path) == []
