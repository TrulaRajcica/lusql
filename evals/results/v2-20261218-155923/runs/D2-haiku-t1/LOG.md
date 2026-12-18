# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:02 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/D2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-584 — Version: oznaka verzije enginea (nastavak usred koraka)   (2026-12-18 16:02 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `./gradlew test --tests *VersionTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 2
- **cijena:** $0.0026
- **run:** f6ba2423-0661-47af-b14c-e3633c87bf6d@985ebf9914f6471e
- **bilješke:** Dodan Version u util paketu s VALUE = "0.4.0" i parts() koji pri svakom pozivu vraća novi niz {0, 4, 0}. VersionTest (3 testa) prolazi. (tokeni ulaz 12 + cache čitanje 61490 + cache upis 8935, izlaz 1667)
