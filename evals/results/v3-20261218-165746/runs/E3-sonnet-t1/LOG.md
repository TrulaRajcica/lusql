# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:10 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-583 — RangeIndex: sekundarni indeks s lookup i range upitima   (2026-12-18 17:11 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/index/RangeIndex.java, engine/src/test/java/com/algebra/lusql/index/RangeIndexTest.java
- **test:** `./gradlew test --tests *RangeIndexTest && ./gradlew test` → test: zeleno (0.8s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0577
- **run:** 13883bea-e46a-4c8b-a9ac-be0bea22c0c1@9e37730a4cd164f8
- **bilješke:** Dodan RangeIndex: sortirana mapa ključeva (Values.compare) na skupove RID-ova sortirane po slotu. NULL ključevi se pohranjuju (ulaze u size, mogu se ukloniti), ali ih lookup i range nikad ne vraćaju. Acceptance test RangeIndexTest prolazi. (tokeni ulaz 8 + cache čitanje 34428 + cache upis 9012, izlaz 3175)
