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

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 16:06 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0547
- **run:** 989d8b34-d647-49ae-98a1-a6d2c2cd58a6@1564cc38325841ca
- **bilješke:** Dodan Aggregates s metodama countStar/count/sum/avg/min/max po SQL semantici. NULL-ovi se preskaču, prazna ili potpuno NULL lista daje null. Zbroj i prosjek preko BigInteger/BigDecimal; sum baca ArithmeticException samo ako konačni zbroj ne stane u long. min/max koriste Values.compare. AggregatesTest prolazi. (tokeni ulaz 8 + cache čitanje 34170 + cache upis 8647, izlaz 2969)
