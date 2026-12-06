from harness.cli import main


def test_init_pa_status(tmp_path, capsys):
    assert main(["--root", str(tmp_path), "status"]) == 1
    assert main(["--root", str(tmp_path), "init"]) == 0
    assert main(["--root", str(tmp_path), "init"]) == 0          # idempotentno
    assert main(["--root", str(tmp_path), "status"]) == 0
    out = capsys.readouterr().out
    assert "već postoji" in out and "verzija stanja : 1" in out
