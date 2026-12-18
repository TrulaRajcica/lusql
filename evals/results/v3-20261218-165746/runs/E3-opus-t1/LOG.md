# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:11 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 17:12 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1624
- **run:** cc18747c-9f2b-4269-a756-562ef6e76133@00877517d715d63d
- **bilješke:** Added RangeIndex: TreeMap ordered by Values.compare, RIDs ordered by slot; NULL keys kept separately (counted in size, never returned by lookup/range); fresh result lists; O(log n + k). (tokeni ulaz 10 + cache čitanje 55137 + cache upis 12984, izlaz 4321)
