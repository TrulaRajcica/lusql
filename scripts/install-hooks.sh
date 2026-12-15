#!/usr/bin/env bash
# Uključi verzionirane git hookove iz .githooks/ (idempotentno — ponovno pokretanje ništa ne mijenja).
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
git -C "$ROOT" config core.hooksPath .githooks
chmod +x "$ROOT"/.githooks/* "$ROOT"/scripts/*.sh
echo "git hookovi: $(git -C "$ROOT" config core.hooksPath)"
