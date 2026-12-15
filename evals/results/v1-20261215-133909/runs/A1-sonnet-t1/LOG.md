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

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:40 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0410
- **run:** 7b5a3ec1-60df-4797-97a4-0d3ae2e9a001
- **bilješke:** Dodana je klasa `SqlText` s metodama `quote` i `unquote` po pravilima gramatike. Dodan je i `SqlTextTest` s acceptance slučajevima i nekoliko rubnih. (tokeni ulaz 6 + cache čitanje 17277 + cache upis 10213, izlaz 1368)
