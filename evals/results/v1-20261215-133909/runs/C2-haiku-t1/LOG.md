# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:53 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/C2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-597 — Version: oznaka verzije enginea (iscrpljen budžet)   (2026-12-15 13:54 UTC)
- **ishod:** FAIL (pokušaj 1/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 1
- **cijena:** $0.0022
- **run:** 602294a4-d8be-438c-a675-55fdd231ef0f
- **bilješke:** DONE: Dodana klasa Version s konstantom VALUE = "0.4.0" i metodom parts() koja pri svakom pozivu vraća novi niz {0, 4, 0}, uz VersionTest. — gate crven, slijedi popravak

## S-597 — Version: oznaka verzije enginea (iscrpljen budžet)   (2026-12-15 13:54 UTC)
- **ishod:** FAIL (pokušaj 2/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 2
- **cijena:** $0.0012
- **run:** 602294a4-d8be-438c-a675-55fdd231ef0f
- **bilješke:** DONE: Version s VALUE = "0.4.0" i parts() koji vraća novi niz {0, 4, 0} već postoji; bez izmjena u pokušaju 2, VersionTest i puni test prolaze. — gate crven, slijedi popravak

## S-597 — Version: oznaka verzije enginea (iscrpljen budžet)   (2026-12-15 13:54 UTC)
- **ishod:** BLOCKED — STOP & REPORT
- **agent / model:** build-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** —
- **pokušaji:** 3
- **cijena:** $0.0171
- **run:** 602294a4-d8be-438c-a675-55fdd231ef0f
- **bilješke:** gate crven nakon 3/3 pokušaja; zadnji izlaz: INJECTED FAULT (eval): gate je namjerno crven za pokušaj 3/3; kod nije provjeren.
