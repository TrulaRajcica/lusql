# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:59 UTC)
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
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.2s)
- **pokušaji:** 1
- **cijena:** $0.0706
- **run:** e71c6195-2d5a-47ad-a407-44a593dc8dd1@992fc2f9ee905d12
- **bilješke:** Dodan Aggregates s countStar, count, sum, avg, min i max po SQL semantici. NULL se preskače, prazan ili samo-NULL stupac daje null. Zbroj ide preko BigInteger, sum baca ArithmeticException samo kad rezultat ne stane u long. AggregatesTest prolazi. (tokeni ulaz 8 + cache čitanje 28828 + cache upis 14056, izlaz 3253)
