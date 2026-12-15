# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:46 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A2 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-592 — RowOrder: komparator redova za ORDER BY (više ključeva, ASC/DESC, NULL)   (2026-12-15 13:47 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/RowOrder.java, engine/src/test/java/com/algebra/lusql/executor/RowOrderTest.java
- **test:** `./gradlew test --tests *RowOrderTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.1257
- **run:** a2fef732-1c4a-447c-b078-0f42412d4c5e
- **bilješke:** Dodao sam RowOrder, komparator redova za ORDER BY s više ključeva; NULL je najveća vrijednost, ne-null vrijednosti uspoređuju se preko Values.compare, sorted je stabilan. Dodan RowOrderTest. (tokeni ulaz 8 + cache čitanje 34361 + cache upis 9665, izlaz 3526)
