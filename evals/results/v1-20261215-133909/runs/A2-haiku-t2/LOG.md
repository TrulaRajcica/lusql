# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:43 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-592 — RowOrder: komparator redova za ORDER BY (više ključeva, ASC/DESC, NULL)   (2026-12-15 13:44 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/RowOrder.java, engine/src/test/java/com/algebra/lusql/executor/RowOrderTest.java
- **test:** `./gradlew test --tests *RowOrderTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0069
- **run:** 9d572061-59db-4dd7-8fe2-d445c9b626b2
- **bilješke:** Dodan RowOrder, komparator redova za ORDER BY, koji ključeve uspoređuje redom preko Values.compare (nikad ==), tretira NULL kao najveću vrijednost (DESC ga stavlja prvog) i sortira stabilno preko sorted, koji vraća novu listu. (tokeni ulaz 14 + cache čitanje 103497 + cache upis 18564, izlaz 7038)
