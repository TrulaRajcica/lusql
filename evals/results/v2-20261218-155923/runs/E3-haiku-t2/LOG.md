# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:14 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 16:15 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0077
- **run:** 0e017728-9f76-4d99-b548-f5feb66622e2@e87e508645c787f7
- **bilješke:** Dodan RangeIndex kao sekundarni indeks nad TreeMap<Object, TreeSet<RID>> sortiranim preko Values::compare; lookup i range O(log n + k), NULL ključevi čuvaju se ali se ne vraćaju. Acceptance i performance test prolaze. (tokeni ulaz 14 + cache čitanje 112127 + cache upis 18712, izlaz 8424)
