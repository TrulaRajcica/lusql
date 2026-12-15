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

## S-592 — RowOrder: komparator redova za ORDER BY (više ključeva, ASC/DESC, NULL)   (2026-12-15 13:45 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/RowOrder.java, engine/src/test/java/com/algebra/lusql/executor/RowOrderTest.java
- **test:** `./gradlew test --tests *RowOrderTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.0s)
- **pokušaji:** 1
- **cijena:** $0.0586
- **run:** d8cb5b21-75a6-474a-a73f-b19679d5ee89
- **bilješke:** Dodan je RowOrder, komparator redova za ORDER BY. Uspoređuje više ključeva s ASC/DESC i tretira NULL kao najveću vrijednost. Ne-null vrijednosti uspoređuje preko Values.compare. sorted vraća novu, stabilno sortiranu listu. RowOrderTest prolazi. (tokeni ulaz 8 + cache čitanje 34381 + cache upis 9034, izlaz 3260)
