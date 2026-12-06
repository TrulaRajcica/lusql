import pytest

from harness.logbook import LogEntry, Logbook, LogTamperedError


def entry(step="S-101", outcome="PASS"):
    return LogEntry(step_id=step, title="Type enum", agent="storage-agent", model="claude-haiku-5-5",
                    outcome=outcome, test_command="./gradlew test --tests *TypeTest", test_result="PASS (7/7)",
                    attempts=1, files=["Type.java", "TypeTest.java"], cost_usd=0.0012, run_id="r1")


def test_upisi_se_dodaju_redom(tmp_path):
    lb = Logbook(tmp_path / "LOG.md", tmp_path / "log.sha256")
    lb.append(entry("S-101"))
    lb.append(entry("S-102"))
    text = (tmp_path / "LOG.md").read_text()
    assert text.index("S-101") < text.index("S-102")
    assert "storage-agent / claude-haiku-5-5" in text and "./gradlew test --tests *TypeTest" in text


def test_rucna_izmjena_loga_se_otkriva(tmp_path):
    lb = Logbook(tmp_path / "LOG.md", tmp_path / "log.sha256")
    lb.append(entry("S-101"))
    p = tmp_path / "LOG.md"
    p.write_text(p.read_text().replace("PASS", "PASS (prepravljeno)"))
    with pytest.raises(LogTamperedError):
        lb.append(entry("S-102"))


def test_log_bez_hasha_nije_od_harnessa(tmp_path):
    (tmp_path / "LOG.md").write_text("# rucno napisan log\n")
    with pytest.raises(LogTamperedError):
        Logbook(tmp_path / "LOG.md", tmp_path / "log.sha256").append(entry())


def test_obrisan_log_se_otkriva(tmp_path):
    lb = Logbook(tmp_path / "LOG.md", tmp_path / "log.sha256")
    lb.append(entry())
    (tmp_path / "LOG.md").unlink()
    with pytest.raises(LogTamperedError):
        lb.append(entry("S-102"))
