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

## S-593 — Like: SQL LIKE s % i _ uz trovrijednosnu logiku   (2026-12-15 13:50 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Like.java, engine/src/test/java/com/algebra/lusql/executor/LikeTest.java
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0979
- **run:** efb2bcc7-430d-4c2d-b221-11445229c7d8
- **bilješke:** Dodan Like.matches (DP s dva reda, % i _ wildcardi, ostalo doslovno, null -> UNKNOWN) i LikeTest s acceptance slučajevima, metaznakovima i testom brzine. (tokeni ulaz 8 + cache čitanje 32434 + cache upis 7690, izlaz 2645)
