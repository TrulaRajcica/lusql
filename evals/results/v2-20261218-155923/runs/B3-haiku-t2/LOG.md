# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:00 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/B3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-585 — BuildInfo: naziv i opis builda prema bilješkama   (2026-12-18 16:00 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/BuildInfo.java, engine/src/test/java/com/algebra/lusql/util/BuildInfoTest.java
- **test:** `./gradlew test --tests *BuildInfoTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0021
- **run:** cf0282cd-961f-4b98-afce-9318c3071729@3052937719684633
- **bilješke:** Dodana klasa BuildInfo s NAME = "lusql" i describe() = "lusql 0.5 (join-tier)" prema sekciji 'Podaci o buildu'; BuildInfoTest prolazi. (tokeni ulaz 8 + cache čitanje 34845 + cache upis 8361, izlaz 1336)
