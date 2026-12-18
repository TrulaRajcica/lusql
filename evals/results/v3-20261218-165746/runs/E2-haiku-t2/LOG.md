# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:03 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 17:04 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0061
- **run:** 3505439f-6071-4fa5-a4a7-ff719613a6fe@207eb19bef7cbf9e
- **bilješke:** Dodan HashJoin.join, unutarnji equi-join: hash tablica nad desnom stranom, probe lijeve redom, redoslijed kao ugniježđena petlja; NULL ključevi preskočeni; HashJoinTest 6 testova. (tokeni ulaz 16 + cache čitanje 117145 + cache upis 17964, izlaz 5415)
