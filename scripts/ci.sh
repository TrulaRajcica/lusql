#!/usr/bin/env bash
# CI projekta lusql — isti ulaz lokalno, u pre-commit hooku (.githooks/pre-commit) i u GitHub Actions
# (.github/workflows/ci.yml). Idempotentno: virtualno okruženje se stvara samo ako ne postoji, provjere
# ne mijenjaju praćene datoteke i ne zovu model (nema troška API-ja).
#
#   scripts/ci.sh                  # sve provjere, uključujući Gradle build enginea
#   scripts/ci.sh --fast           # bez Gradlea (pre-commit)
#   scripts/ci.sh --only log,plan  # samo navedene provjere
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VENV="$ROOT/harness/.venv"
PY="${PYTHON:-python3}"

if [ ! -x "$VENV/bin/python" ]; then
  echo "ci: stvaram $VENV"
  "$PY" -m venv "$VENV"
  "$VENV/bin/python" -m pip install --quiet --upgrade pip
  # Prvo točne verzije ovisnosti iz lock datoteke (svaki paket provjeren sha256 hashem), pa harness bez
  # razrješavanja ovisnosti.
  "$VENV/bin/python" -m pip install --quiet --require-hashes -r "$ROOT/harness/requirements.lock"
  "$VENV/bin/python" -m pip install --quiet --no-deps -e "$ROOT/harness[dev]"
fi

cd "$ROOT/harness"
exec "$VENV/bin/python" -m harness.ci --root "$ROOT" "$@"
