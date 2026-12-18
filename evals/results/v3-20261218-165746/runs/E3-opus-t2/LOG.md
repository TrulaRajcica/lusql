# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:13 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 17:14 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1587
- **run:** a546be1d-9b9b-4fda-90f4-927feca01092@c98609259f5bd987
- **bilješke:** Added RangeIndex, a secondary index on one column, and its tests. Keys are kept in sorted order via Values.compare and RIDs within a key by slot(). NULL keys count in size() and can be removed, but lookup and range never return them. Duplicate pairs are ignored. An inverted or empty range returns an empty list. A key of the wrong type throws IllegalArgumentException. (tokeni ulaz 8 + cache čitanje 39284 + cache upis 12943, izlaz 4303)
