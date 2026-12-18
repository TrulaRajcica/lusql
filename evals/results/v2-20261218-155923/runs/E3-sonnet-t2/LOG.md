# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:16 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 16:17 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0581
- **run:** 27d29594-c5c3-477e-8b83-4a830ee856cc@2e9908f884ca7db3
- **bilješke:** Dodan je RangeIndex, sekundarni indeks nad TreeMap (usporedba preko Values.compare) sa skupom slotova po ključu. NULL parovi čuvaju se zasebno: size ih broji i remove ih uklanja, a lookup i range ih ne vraćaju. RangeIndexTest prolazi. (tokeni ulaz 8 + cache čitanje 34751 + cache upis 9150, izlaz 3170)
