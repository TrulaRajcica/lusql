# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:37 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:37 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0043
- **run:** 68dfd9c5-7956-4e06-9fa9-a4629e61eacd
- **bilješke:** Dodana klasa SqlText s quote i unquote (NULL, '' escape, IllegalArgumentException "invalid string literal: ", NPE za null); acceptance testovi SqlTextTest prolaze. (tokeni ulaz 10 + cache čitanje 52389 + cache upis 17196, izlaz 3316)
