# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:04 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 17:05 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0341
- **run:** e45cb722-ddc9-4dd2-aacb-20e2dc6eb323@6119e9217d9ec301
- **bilješke:** Dodan HashJoin.join: hash tablica nad desnom stranom, prolaz lijeve redom, redoslijed kao ugniježđena petlja; NULL ključevi preskočeni. HashJoinTest prolazi. (tokeni ulaz 4 + cache čitanje 13681 + cache upis 3948, izlaz 2286)
