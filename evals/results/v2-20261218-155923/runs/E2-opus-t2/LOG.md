# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:12 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-582 — HashJoin: unutarnji equi-join preko hash tablice   (2026-12-18 16:13 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/HashJoin.java, engine/src/test/java/com/algebra/lusql/executor/HashJoinTest.java
- **test:** `./gradlew test --tests *HashJoinTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.1382
- **run:** de2fcae2-fc58-4be0-ab0b-654b5ce6e2e0@2a3a57819f785218
- **bilješke:** Dodao sam HashJoin.join: hash tablica desne strane, redoslijed kao kod ugniježđene petlje, NULL ključevi se preskaču. HashJoinTest pokriva acceptance, NULL, Boolean, usporedbu s ugniježđenom petljom, NPE i performanse. (tokeni ulaz 8 + cache čitanje 34737 + cache upis 10243, izlaz 4000)
