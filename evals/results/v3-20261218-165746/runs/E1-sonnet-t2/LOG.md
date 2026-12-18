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

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 17:00 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0647
- **run:** 2f5c7537-f65c-44a7-8253-429c29635d3d@a612bcb0d847fea7
- **bilješke:** Dodan Aggregates s metodama countStar, count, sum, avg, min i max. NULL-ovi se preskaču, a prazna ili potpuno NULL lista daje null (count daje 0). sum i avg zbrajaju preko BigInteger, sum baca ArithmeticException samo kad konačni zbroj ne stane u long. (tokeni ulaz 8 + cache čitanje 35729 + cache upis 8634, izlaz 3954)
