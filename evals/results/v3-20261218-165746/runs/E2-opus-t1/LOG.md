# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:06 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 17:06 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1788
- **run:** c5e98059-032d-420f-a7ed-9f27f64b0e97@a62e9cd545a0ee5a
- **bilješke:** Dodan je HashJoin.join: hash tablica nad desnom stranom, prolaz lijevim redovima, isti redoslijed kao ugniježđena petlja, NULL ključevi se preskaču; HashJoinTest prolazi. (tokeni ulaz 10 + cache čitanje 58293 + cache upis 15759, izlaz 4413)
