# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:04 UTC)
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
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Aggregates.java, engine/src/test/java/com/algebra/lusql/executor/AggregatesTest.java
- **test:** `./gradlew test --tests *AggregatesTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0061
- **run:** 3effea66-f6fd-4ad0-bb98-b184b0455f88@90ba26353eeecff4
- **bilješke:** Dodane agregatne funkcije COUNT(*), COUNT, SUM, AVG, MIN i MAX nad listom vrijednosti stupca, s NULL semantikom SQL-a. SUM računa u BigInteger i provjerava overflow samo na konačnom zbroju, AVG u BigDecimal, MIN/MAX preko Values.compare. (tokeni ulaz 12 + cache čitanje 86867 + cache upis 18415, izlaz 5809)
