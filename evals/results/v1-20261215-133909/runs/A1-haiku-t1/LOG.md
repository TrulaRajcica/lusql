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

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:39 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0040
- **run:** d2dcea8d-8f92-445d-850a-8e582fe441b3
- **bilješke:** Dodana klasa SqlText s quote i unquote (NULL kao posebna riječ, '' escape, IllegalArgumentException "invalid string literal: ", NPE za null) i SqlTextTest. (tokeni ulaz 12 + cache čitanje 70204 + cache upis 12156, izlaz 3613)
