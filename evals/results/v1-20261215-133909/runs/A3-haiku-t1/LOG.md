# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:47 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-593 — Like: SQL LIKE s % i _ uz trovrijednosnu logiku   (2026-12-15 13:47 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Like.java, engine/src/test/java/com/algebra/lusql/executor/LikeTest.java
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0029
- **run:** 7d300e7a-70f3-4ba7-9a5e-88f5dec87d56
- **bilješke:** Dodan Like.matches kao DP po redcima (O(len(value)·len(pattern))), % i _ jedini specijalni znakovi, NULL daje UNKNOWN, regex metaznakovi doslovni. LikeTest pokriva sve slučajeve plus timeout. (tokeni ulaz 8 + cache čitanje 33759 + cache upis 8192, izlaz 3029)
