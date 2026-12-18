# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:10 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 16:10 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0640
- **run:** 03a901af-1745-4136-aba1-531e24aeaa8a@8642cdd9c6bb6c66
- **bilješke:** Dodan HashJoin.join: hash tablica nad desnom stranom, prolaz lijeve redom, NULL ključevi se ne spajaju; HashJoinTest prolazi. (tokeni ulaz 12 + cache čitanje 61939 + cache upis 10312, izlaz 3202)
