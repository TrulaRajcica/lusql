# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:00 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 17:01 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1844
- **run:** 2abf7f26-6b6c-41b9-b002-51503a670e9f@dbb5e464657e2aed
- **bilješke:** Added Aggregates: COUNT(*), COUNT, SUM, AVG, MIN, MAX with SQL NULL semantics, BigInteger accumulation, ArithmeticException on long overflow of SUM; AggregatesTest covers acceptance, NULLs, empty input, long limits. (tokeni ulaz 10 + cache čitanje 48280 + cache upis 17848, izlaz 4274)
