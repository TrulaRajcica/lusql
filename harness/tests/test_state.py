import json

import pytest

from harness.state import HarnessState, StaleStateError, StateStore, StepState


def test_prazno_stanje_kad_nema_datoteke(tmp_path):
    s = StateStore(tmp_path).load()
    assert s.version == 0 and s.steps == {}


def test_spremanje_dize_verziju_i_biljezi_provenance(tmp_path):
    store = StateStore(tmp_path)
    s = store.save(HarnessState(), expected_version=0, by="cli", reason="init")
    assert s.version == 1
    on_disk = store.load()
    assert on_disk.version == 1 and on_disk.updated_by == "cli" and on_disk.reason == "init"
    assert on_disk.updated_at is not None


def test_zastarjelo_stanje_se_odbija(tmp_path):
    store = StateStore(tmp_path)
    store.save(HarnessState(), expected_version=0, by="a", reason="1")
    stari = store.load()                       # dvije kopije iste verzije
    novi = store.load()
    novi.phase = 1
    store.save(novi, expected_version=novi.version, by="b", reason="2")
    stari.phase = 99
    with pytest.raises(StaleStateError):
        store.save(stari, expected_version=stari.version, by="a", reason="pregaziti?")
    assert store.load().phase == 1             # novo stanje nije pregaženo


def test_svaka_verzija_ostavlja_checkpoint(tmp_path):
    store = StateStore(tmp_path)
    s = store.save(HarnessState(), expected_version=0, by="t", reason="1")
    s.steps["S-001"] = StepState(id="S-001", status="done", attempts=1)
    store.save(s, expected_version=1, by="t", reason="2")
    assert store.checkpoint_versions() == [1, 2]
    assert store.load_checkpoint(1).steps == {}
    assert store.load_checkpoint(2).steps["S-001"].status == "done"


def test_round_trip_koraka(tmp_path):
    store = StateStore(tmp_path)
    s = HarnessState()
    s.steps["S-101"] = StepState(id="S-101", status="blocked", attempts=3, model="claude-opus-5-5", last_error="x")
    store.save(s, expected_version=0, by="t", reason="r")
    back = store.load().steps["S-101"]
    assert (back.status, back.attempts, back.model, back.last_error) == ("blocked", 3, "claude-opus-5-5", "x")


def test_nepoznat_status_koraka_se_odbija():
    with pytest.raises(ValueError):
        StepState(id="S-1", status="gotovo-ish")


def test_nema_ostataka_tmp_datoteka(tmp_path):
    store = StateStore(tmp_path)
    store.save(HarnessState(), expected_version=0, by="t", reason="r")
    assert not list(tmp_path.rglob("*.tmp"))
    json.loads(store.path.read_text())          # ispravan JSON
