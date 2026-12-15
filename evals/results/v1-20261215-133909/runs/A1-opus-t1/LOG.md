# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:41 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-591 — SqlText: quote i unquote SQL string literala   (2026-12-15 13:41 UTC)
- **ishod:** PASS
- **agent / model:** parser-agent / claude-opus-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/SqlText.java, engine/src/test/java/com/algebra/lusql/util/SqlTextTest.java
- **test:** `./gradlew test --tests *SqlTextTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0965
- **run:** 3e94137f-0129-47dc-9413-ab73d1c4faa2
- **bilješke:** Dodao sam klasu SqlText: quote/unquote SQL string literala ('' escape, NULL kao posebna riječ), uz SqlTextTest. (tokeni ulaz 6 + cache čitanje 17309 + cache upis 11014, izlaz 1895)
