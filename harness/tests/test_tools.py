import json
import sys

import pytest

from harness.gate import Gate
from harness.policy import PolicyGate, ScriptedApprover
from harness.tools import SCHEMAS, Toolbox, ToolInputError, validate
from harness.trace import Tracer


@pytest.fixture
def box(tmp_path):
    (tmp_path / "engine").mkdir()
    (tmp_path / "docs").mkdir()
    (tmp_path / "docs" / "spec.txt").write_text("specifikacija")
    (tmp_path / ".env").write_text("ANTHROPIC_API_KEY=tajna")
    (tmp_path / "harness").mkdir()
    (tmp_path / "harness" / "policy.py").write_text("# kod harnessa")
    gate = Gate(tmp_path / "engine", {
        "test": [sys.executable, "-c", "import sys; print('TESTS', sys.argv[1:])"],
        "build": [sys.executable, "-c", "import sys; sys.exit(1)"],
    })
    approver = ScriptedApprover([])
    tb = Toolbox(tmp_path, PolicyGate(approver, existing=lambda p: (tmp_path / p).exists()), gate,
                 tracer=Tracer(tmp_path / "runs", run_id="t"))
    tb.approver = approver
    return tb


def err(result):
    return json.loads(result.to_content())["error"]["class"]


def test_definicije_su_strict_i_bez_dodatnih_polja(box):
    for d in box.definitions():
        assert d["strict"] is True
        assert d["input_schema"]["additionalProperties"] is False
    assert [d["name"] for d in box.definitions()] == list(SCHEMAS)       # stabilan poredak (cache)


def test_pisanje_i_citanje_u_engineu(box, tmp_path):
    r = box.call("write_file", {"path": "engine/src/A.java", "content": "class A {}"})
    assert r.ok and r.data["created"] is True
    assert (tmp_path / "engine/src/A.java").read_text() == "class A {}"
    assert box.files_written == ["engine/src/A.java"]
    r = box.call("read_file", {"path": "engine/src/A.java"})
    assert r.ok and r.data["content"] == "class A {}"


def test_citanje_specifikacije_dopusteno(box):
    assert box.call("read_file", {"path": "docs/spec.txt"}).ok


@pytest.mark.parametrize("path", [".env", "harness/policy.py", "../../etc/passwd", "engine/../.env"])
def test_citanje_izvan_dopustenog_odbijeno(box, path):
    r = box.call("read_file", {"path": path})
    assert not r.ok and err(r) == "policy_denied"


def test_pisanje_izvan_enginea_odbijeno(box, tmp_path):
    r = box.call("write_file", {"path": "harness/policy.py", "content": "hakirano"})
    assert not r.ok and err(r) == "policy_denied"
    assert (tmp_path / "harness/policy.py").read_text() == "# kod harnessa"


def test_prepisivanje_postojeceg_testa_bez_odobrenja_odbijeno(box, tmp_path):
    p = "engine/src/test/java/ATest.java"
    assert box.call("write_file", {"path": p, "content": "assert true"}).ok      # novi test: auto
    r = box.call("write_file", {"path": p, "content": "// oslabljen test"})       # postojeći: čovjek
    assert not r.ok and err(r) == "policy_denied"
    assert (tmp_path / p).read_text() == "assert true"
    assert len(box.approver.asked) == 1


def test_nevaljan_ulaz(box):
    assert err(box.call("write_file", {"path": "engine/a"})) == "invalid_input"            # nedostaje content
    assert err(box.call("read_file", {"path": "engine/a", "x": 1})) == "invalid_input"     # višak polja
    assert err(box.call("run_gradle", {"command": "rm"})) == "invalid_input"               # nije u enum
    assert err(box.call("read_file", {"path": 5})) == "invalid_input"                      # krivi tip
    assert err(box.call("bash", {"cmd": "ls"})) == "invalid_input"                         # nema takvog alata


def test_nepostojeca_datoteka(box):
    assert err(box.call("read_file", {"path": "engine/nema.java"})) == "not_found"


def test_run_gradle_vraca_strukturirani_rezultat(box):
    r = box.call("run_gradle", {"command": "test", "test_filter": "*TypeTest"})
    assert r.ok and r.data["passed"] is True and "*TypeTest" in r.data["output_tail"]
    r = box.call("run_gradle", {"command": "build"})
    assert r.ok and r.data["passed"] is False and r.data["returncode"] == 1


def test_run_gradle_odbija_injekciju_u_filtru(box):
    r = box.call("run_gradle", {"command": "test", "test_filter": "x; rm -rf /"})
    assert not r.ok and err(r) == "gate_not_allowed"


def test_filter_samo_uz_test(box):
    assert err(box.call("run_gradle", {"command": "build", "test_filter": "*X"})) == "invalid_input"


def test_finish_i_blocked_su_signali(box):
    assert box.call("finish", {"summary": "gotovo"}).signal == "finish"
    r = box.call("report_blocked", {"reason": "nejasno sučelje", "missing": "tip povratne vrijednosti"})
    assert r.signal == "blocked" and "povratne" in r.message


def test_prevelik_sadrzaj(box):
    r = box.call("write_file", {"path": "engine/big.txt", "content": "x" * 300_000})
    assert not r.ok and err(r) == "too_large"


def test_svaki_poziv_alata_ide_u_trace(box):
    box.call("read_file", {"path": ".env"})
    box.call("list_dir", {"path": "engine"})
    tools = [e for e in box.tracer.read() if e["kind"] == "tool"]
    assert [(e["tool"], e["ok"]) for e in tools] == [("read_file", False), ("list_dir", True)]


def test_validate_bool_nije_integer():
    with pytest.raises(ToolInputError):
        validate({"type": "integer"}, True)
