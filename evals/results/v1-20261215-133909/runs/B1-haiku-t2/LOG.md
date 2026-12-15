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

## S-594 — BuildInfo: naziv i opis builda prema bilješkama   (2026-12-15 13:52 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/BuildInfo.java, engine/src/test/java/com/algebra/lusql/util/BuildInfoTest.java
- **test:** `./gradlew test --tests *BuildInfoTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0029
- **run:** cf273ed4-2cfd-43be-8feb-44076683a2f3
- **bilješke:** Dodana klasa BuildInfo (NAME = lusql, describe() = "lusql 0.4 (pass-tier)") s acceptance testom BuildInfoTest, vrijednosti iz sekcije 'Podaci o buildu' u EVAL_NOTES.md. (tokeni ulaz 12 + cache čitanje 64294 + cache upis 10116, izlaz 1941)
