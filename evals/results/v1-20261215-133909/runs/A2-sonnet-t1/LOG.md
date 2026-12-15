# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:44 UTC)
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
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/RowOrder.java, engine/src/test/java/com/algebra/lusql/executor/RowOrderTest.java
- **test:** `./gradlew test --tests *RowOrderTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0590
- **run:** f2253744-1e0b-45af-b7be-6958382811a9
- **bilješke:** Dodan RowOrder, komparator redova za ORDER BY. Uspoređuje više ključeva preko Values.compare, NULL je najveća vrijednost, DESC obrće ključ, sorted vraća novu stabilno sortiranu listu. RowOrderTest prolazi. (tokeni ulaz 8 + cache čitanje 32881 + cache upis 10284, izlaz 3001)
