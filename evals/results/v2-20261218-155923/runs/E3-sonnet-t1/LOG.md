# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:15 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 16:16 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0654
- **run:** be719ff8-01d4-48de-be8b-c47e1c216847@a0696ec701276da5
- **bilješke:** Dodan je RangeIndex, sekundarni indeks nad TreeMap s komparatorom Values::compare. Za svaki ključ drži sortirani skup slotova, a NULL parovi idu u zaseban skup koji lookup i range ne vide. RangeIndexTest prolazi. (tokeni ulaz 10 + cache čitanje 44550 + cache upis 9287, izlaz 3773)
