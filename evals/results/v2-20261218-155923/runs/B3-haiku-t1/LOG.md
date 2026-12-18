# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 15:59 UTC)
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
- **cijena:** $0.0030
- **run:** ed220bc5-14cc-4e54-81f4-e8ce59fdb79a@8721f65bbef3d65c
- **bilješke:** Dodao BuildInfo s NAME = "lusql" i describe() koji vraća "lusql 0.5 (join-tier)", te BuildInfoTest. (tokeni ulaz 10 + cache čitanje 43537 + cache upis 14000, izlaz 1575)
