# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:49 UTC)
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
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0377
- **run:** 1e8bb7a4-1ae9-4ad2-bd1a-f2ba5041c612
- **bilješke:** Dodan Like.matches: iterativni DP O(n·m) bez regexa, null daje UNKNOWN; LikeTest (acceptance, regex znakovi doslovni, vremenski test) prolazi. (tokeni ulaz 6 + cache čitanje 23036 + cache upis 6181, izlaz 1998)
