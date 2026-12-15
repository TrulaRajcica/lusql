# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:50 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-593 — Like: SQL LIKE s % i _ uz trovrijednosnu logiku   (2026-12-15 13:51 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Like.java, engine/src/test/java/com/algebra/lusql/executor/LikeTest.java
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0810
- **run:** fec0120e-77f4-4fd3-a28f-34c808caf0ee
- **bilješke:** Napravljen Like.matches (DP nad prefiksima, O(n*m), NULL -> UNKNOWN, % i _ jedini posebni znakovi) i LikeTest s acceptance slučajevima i testom performansi. (tokeni ulaz 6 + cache čitanje 22658 + cache upis 5060, izlaz 2556)
