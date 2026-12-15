# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:39 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:40 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0038
- **run:** 5ecf4c31-7636-40e2-9492-6a3b9275c043
- **bilješke:** Dodana klasa SqlText u paketu com.algebra.lusql.util s quote (null → NULL, apostrofi se udvostručuju) i unquote (null → NPE, NULL bilo koje veličine → null, '' → ', sve ostalo → IllegalArgumentException "invalid string literal: "). SqlTextTest pokriva acceptance kriterije i round-trip. (tokeni ulaz 10 + cache čitanje 57703 + cache upis 12200, izlaz 3352)
