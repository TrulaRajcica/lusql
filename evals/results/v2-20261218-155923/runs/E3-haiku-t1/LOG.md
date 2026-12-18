# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:13 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 16:14 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0079
- **run:** 957d0714-bce3-4e85-9813-6069068a5567@f81c2dad453ef198
- **bilješke:** Dodan RangeIndex, sekundarni indeks nad TreeMap-om uređenom preko Values.compare, s TreeSet<RID> po slotu uz svaki ključ; NULL ključevi se čuvaju odvojeno (broje se u size, remove ih uklanja, lookup/range ih ne vraćaju). RangeIndexTest (12 testova) prolazi. (tokeni ulaz 18 + cache čitanje 152845 + cache upis 18859, izlaz 8103)
