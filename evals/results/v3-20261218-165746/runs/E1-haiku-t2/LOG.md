# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:58 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v3/E1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-581 — Aggregates: COUNT/SUM/AVG/MIN/MAX nad stupcem po SQL semantici   (2026-12-18 16:59 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0059
- **run:** 36478118-bf33-49e4-9c9b-5a553264a940@b60b1817a68dd8f3
- **bilješke:** Dodan Aggregates s metodama countStar, count, sum, avg, min i max po SQL semantici; NULL-ovi se preskaču (osim COUNT(*)), prazan ili samo-NULL ulaz daje null, sum baca ArithmeticException na prekoračenju longa, avg računa u BigInteger/BigDecimal. AggregatesTest pokriva acceptance, NULL slučajeve, granice longa i nepromjenjivost liste. (tokeni ulaz 10 + cache čitanje 67913 + cache upis 19063, izlaz 5737)
