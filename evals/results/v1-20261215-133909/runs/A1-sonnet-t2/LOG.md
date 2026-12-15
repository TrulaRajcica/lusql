# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:40 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:41 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0289
- **run:** 1c8ebe4c-f548-42e4-96a9-48b3d5faa647
- **bilješke:** Dodana je klasa SqlText s metodama quote i unquote po pravilima iz koraka. SqlTextTest pokriva sve acceptance slučajeve plus rubne (”, '''', razmaci, ''') i prolazi kroz run_gradle. (tokeni ulaz 6 + cache čitanje 22430 + cache upis 5085, izlaz 1393)
