# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:42 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:42 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0574
- **run:** f51035ec-25fb-48b2-a29e-e623883112f6
- **bilješke:** Dodana klasa SqlText (quote/unquote) i SqlTextTest u paketu com.algebra.lusql.util; sub-agent javlja da SqlTextTest prolazi. (tokeni ulaz 4 + cache čitanje 13672 + cache upis 3641, izlaz 1821)
