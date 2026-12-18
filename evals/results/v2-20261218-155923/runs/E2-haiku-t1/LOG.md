# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:08 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 16:09 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0079
- **run:** 967faeb5-9c9e-4014-8ca0-25008350d670@555ed93214fb1364
- **bilješke:** Dodan HashJoin.join (hash tablica nad desnom stranom, redoslijed kao ugniježđena petlja, NULL ključevi preskočeni, NPE za null ulaze); HashJoinTest pokriva acceptance, NULL, duplikate, poredak, nepromjenjivost i 50 000 x 50 000 < 1 s. (tokeni ulaz 12 + cache čitanje 93154 + cache upis 23246, izlaz 8068)
