# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:09 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 17:10 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0076
- **run:** 257b1987-5146-4f22-921e-bbc0212f4c99@de0b49a32a5c8962
- **bilješke:** Dodan RangeIndex kao skup parova (ključ, RID) nad TreeMap-om sortiranim preko Values::compare, RID-ovi po ključu sortirani po slotu. NULL ključevi se drže odvojeno: ulaze u size() i mogu se ukloniti, ali nikad ne prolaze lookup ni range. Acceptance scenarij i dodatni testovi prolaze (14/14). (tokeni ulaz 20 + cache čitanje 170299 + cache upis 18669, izlaz 7218)
