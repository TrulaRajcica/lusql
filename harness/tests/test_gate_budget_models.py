import sys

import pytest

from harness import models
from harness.budget import Budget, BudgetExceeded
from harness.gate import Gate, GateCommandNotAllowed


# --- gate ---------------------------------------------------------------

def py(code: str) -> list[str]:
    return [sys.executable, "-c", code]


def test_gate_zeleno_i_crveno(tmp_path):
    g = Gate(tmp_path, {"ok": py("print('BUILD SUCCESSFUL')"), "fail": py("import sys; print('FAILED'); sys.exit(1)")})
    ok, bad = g.run("ok"), g.run("fail")
    assert ok.passed and "BUILD SUCCESSFUL" in ok.output_tail
    assert not bad.passed and bad.returncode == 1


def test_gate_odbija_naredbe_izvan_bijele_liste(tmp_path):
    with pytest.raises(GateCommandNotAllowed):
        Gate(tmp_path, {"test": py("pass")}).run("rm")


@pytest.mark.parametrize("arg", ["; rm -rf /", "--init-script", "$(whoami)", "a b"])
def test_gate_odbija_sumnjive_argumente(tmp_path, arg):
    with pytest.raises(GateCommandNotAllowed):
        Gate(tmp_path, {"test": py("pass")}).run("test", ["--tests", arg])


def test_gate_dopusta_filter_testova(tmp_path):
    r = Gate(tmp_path, {"test": py("import sys; print(sys.argv[1:])")}).run("test", ["--tests", "*TypeTest"])
    assert r.passed and "*TypeTest" in r.output_tail


def test_gate_timeout(tmp_path):
    r = Gate(tmp_path, {"slow": py("import time; time.sleep(5)")}, timeout_s=0.3).run("slow")
    assert not r.passed and r.timed_out


# --- budžet -------------------------------------------------------------

def test_budzet_pokusaja():
    b = Budget(max_attempts=2)
    assert b.start_attempt() == 1 and b.start_attempt() == 2
    with pytest.raises(BudgetExceeded) as e:
        b.start_attempt()
    assert e.value.kind == "attempts"


def test_budzet_vremena():
    t = [0.0]
    b = Budget(max_seconds=60, _clock=lambda: t[0])
    b.start_attempt()
    t[0] = 61
    with pytest.raises(BudgetExceeded) as e:
        b.start_attempt()
    assert e.value.kind == "time"


def test_budzet_cijene():
    b = Budget(max_cost_usd=1.0)
    b.start_attempt()
    b.add_cost(1.5)
    with pytest.raises(BudgetExceeded) as e:
        b.check()
    assert e.value.kind == "cost"


# --- modeli -------------------------------------------------------------

def test_cijena_poziva():
    # Sonnet 5.5: $2 / $10 po milijun tokena
    assert models.cost_usd("claude-sonnet-5-5", 1_000_000, 100_000) == pytest.approx(3.0)


def test_eskalacija():
    assert models.escalate("claude-haiku-5-5") == "claude-sonnet-5-5"
    assert models.escalate("claude-sonnet-5-5") == "claude-opus-5-5"
    assert models.escalate("claude-opus-5-5") == "claude-opus-5-5"


def test_model_po_pokusaju():
    seq = [models.model_for_attempt("claude-sonnet-5-5", a, escalate_after=2) for a in (1, 2, 3)]
    assert seq == ["claude-sonnet-5-5", "claude-sonnet-5-5", "claude-opus-5-5"]


def test_nepoznat_model():
    with pytest.raises(ValueError):
        models.cost_usd("gpt-whatever", 1, 1)


def test_gate_uvijek_stvarno_pokrece_testove():
    from harness.gate import DEFAULT_COMMANDS
    for name in ("test", "build"):
        argv = DEFAULT_COMMANDS[name]
        assert "cleanTest" in argv and argv.index("cleanTest") < argv.index(name)
