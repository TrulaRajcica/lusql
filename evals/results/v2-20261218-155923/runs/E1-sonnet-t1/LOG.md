# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:05 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/E1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 16:05 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (1.0s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0509
- **run:** efb8b872-9993-43a5-851b-5d7d2f4a9386@fd20768f5d308792
- **bilješke:** Dodana je klasa Aggregates s metodama countStar, count, sum, avg, min i max. Zbrajanje ide preko BigInteger (longValueExact baca ArithmeticException samo kad konačni zbroj ne stane u long), avg preko BigDecimal-a, min/max preko Values.compare. AggregatesTest prolazi. (tokeni ulaz 6 + cache čitanje 21669 + cache upis 7348, izlaz 3031)
