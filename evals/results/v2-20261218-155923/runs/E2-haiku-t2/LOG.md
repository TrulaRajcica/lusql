# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:09 UTC)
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
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0060
- **run:** ae12ad12-e312-4f08-a5f0-2fb62497370f@8c5287d699367bb6
- **bilješke:** Dodan HashJoin.join kao unutarnji equi-join: desna strana se hashira po ključu, lijeva se prolazi redom, redoslijed kao kod ugniježđene petlje; NULL ključevi se preskaču. HashJoinTest pokriva acceptance, NULL, duplikate, redoslijed, nepromjenjivost, NPE i 50 000 ključeva < 1 s. (tokeni ulaz 12 + cache čitanje 90074 + cache upis 18694, izlaz 5464)
