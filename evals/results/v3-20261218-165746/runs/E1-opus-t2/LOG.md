# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 17:01 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 17:02 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.1578
- **run:** fdb1f27f-d11f-4d02-8f65-4321819f6787@53f55b174b056f6e
- **bilješke:** Dodan Aggregates (COUNT(*), COUNT, SUM, AVG, MIN, MAX po SQL semantici, NULL preskočen, SUM baca ArithmeticException samo za konačni preljev, AVG preko BigInteger/BigDecimal) i AggregatesTest. (tokeni ulaz 10 + cache čitanje 51852 + cache upis 12606, izlaz 4217)
