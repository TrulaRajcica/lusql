"""Hash lanac tracea (G3): svaki događaj nosi hash prethodnog retka; izmjena ili brisanje se otkriva."""

import json
import multiprocessing as mp

from harness.trace import GENESIS, Tracer, head, line_hash, verify_chain


def lines(path):
    return path.read_text(encoding="utf-8").splitlines()


def test_lanac_od_prvog_dogadaja(tmp_path):
    t = Tracer(tmp_path, run_id="s")
    for i in range(5):
        t.event("tool", i=i)
    ls = lines(t.path)
    assert json.loads(ls[0])["prev"] == GENESIS
    assert all(json.loads(ls[i])["prev"] == line_hash(ls[i - 1]) for i in range(1, 5))
    assert verify_chain(ls) == (5, 5, None)
    assert head(t.path) == line_hash(ls[-1])


def test_izmjena_i_brisanje_retka_prekidaju_lanac(tmp_path):
    t = Tracer(tmp_path, run_id="s")
    for i in range(4):
        t.event("tool", cost_usd=1.0)
    ls = lines(t.path)
    changed = ls[:]
    changed[1] = changed[1].replace('"cost_usd": 1.0', '"cost_usd": 0.1')
    assert "lanac prekinut" in verify_chain(changed)[2]
    assert "lanac prekinut" in verify_chain(ls[:1] + ls[2:])[2]


def test_stari_dogadaji_bez_lanca_samo_prije_lanca(tmp_path):
    p = tmp_path / "s.jsonl"
    p.write_text(json.dumps({"ts": "1", "kind": "stari"}) + "\n")
    t = Tracer(tmp_path, run_id="s")
    t.event("novi")
    assert verify_chain(lines(p)) == (2, 1, None)
    bad = lines(p) + [json.dumps({"ts": "2", "kind": "bez-prev"})]
    assert "bez prev" in verify_chain(bad)[2]


def _writer(d, n):
    t = Tracer(d, run_id="s")
    for i in range(n):
        t.event("tool", i=i, pad="x" * 300)


def test_istodobni_procesi_ne_lome_lanac(tmp_path):
    ps = [mp.get_context("spawn").Process(target=_writer, args=(tmp_path, 40)) for _ in range(4)]
    for p in ps:
        p.start()
    for p in ps:
        p.join(60)
    assert verify_chain(lines(tmp_path / "s.jsonl")) == (160, 160, None)
