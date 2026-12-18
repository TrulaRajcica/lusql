# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:11 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 16:11 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0639
- **run:** f110e987-5da0-4b8b-b5ca-af9ddbe3e381@e6731e611011fb14
- **bilješke:** Dodan je HashJoin.join, inner equi-join preko HashMap-a. Hash tablica gradi se nad desnom stranom, lijeva se prolazi redom, pa je redoslijed isti kao kod ugniježđene petlje. NULL ključevi se ne spajaju. HashJoinTest prolazi (tri acceptance primjera, NULL ključevi, NPE, 50 000 x 50 000 unutar 1 s). (tokeni ulaz 12 + cache čitanje 62803 + cache upis 10529, izlaz 3129)
