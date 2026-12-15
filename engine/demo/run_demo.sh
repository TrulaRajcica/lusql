#!/usr/bin/env bash
# Demo svih razina: Pass -> 3 -> 4 -> 5. Pokreni iz engine/ (ili bilo gdje; skripta sama ulazi u engine/).
set -euo pipefail
cd "$(dirname "$0")/.."

./gradlew -q installDist

LUSQL=build/install/lusql/bin/lusql

echo "== razina Pass =="
"$LUSQL" demo/1_pass.sql
echo "== razina 3 (join) =="
"$LUSQL" demo/2_join.sql
echo "== razina 4 (indeksi) =="
"$LUSQL" demo/3_index.sql

echo "== razina 5 (perzistencija, dva procesa) =="
DIR=$(mktemp -d)
"$LUSQL" --data "$DIR" demo/4_persist_write.sql
"$LUSQL" --data "$DIR" demo/5_persist_read.sql
