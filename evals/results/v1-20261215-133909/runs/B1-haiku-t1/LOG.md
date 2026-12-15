# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:51 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/B1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-594 — BuildInfo: naziv i opis builda prema bilješkama   (2026-12-15 13:51 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/BuildInfo.java, engine/src/test/java/com/algebra/lusql/util/BuildInfoTest.java
- **test:** `./gradlew test --tests *BuildInfoTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0023
- **run:** da80e407-7145-48cd-aff6-8f2009498119
- **bilješke:** Dodana klasa BuildInfo s NAME = "lusql" i describe() koji vraća "lusql 0.4 (pass-tier)", plus BuildInfoTest s dva acceptance testa. (tokeni ulaz 8 + cache čitanje 33579 + cache upis 10055, izlaz 1420)
