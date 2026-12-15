# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:48 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-593 — Like: SQL LIKE s % i _ uz trovrijednosnu logiku   (2026-12-15 13:49 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Like.java, engine/src/test/java/com/algebra/lusql/executor/LikeTest.java
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0330
- **run:** 86e60137-efc1-4b9a-9102-6f03aacf8597
- **bilješke:** Dodan Like.matches s iterativnim prolazom s vraćanjem na zadnji %, O(n*m), NULL daje UNKNOWN, svi znakovi osim % i _ doslovni. LikeTest prolazi. (tokeni ulaz 6 + cache čitanje 22687 + cache upis 5583, izlaz 1680)
