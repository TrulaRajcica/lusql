# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:07 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 16:08 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1388
- **run:** 7412dd06-879d-490d-ba83-9fdc5bd14555@95daf028d0eb0e38
- **bilješke:** Dodana Aggregates s COUNT(*), COUNT, SUM, AVG, MIN i MAX po SQL semantici (NULL preskočen, SUM preko BigIntegera, AVG preko BigDecimala, MIN/MAX preko Values.compare); AggregatesTest prolazi. (tokeni ulaz 10 + cache čitanje 48563 + cache upis 9908, izlaz 3973)
