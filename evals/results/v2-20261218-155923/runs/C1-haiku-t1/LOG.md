# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-18 16:00 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v2/C1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-18 16:01 UTC)
- **ishod:** FAIL (pokušaj 1/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 1
- **cijena:** $0.0024
- **run:** 91fabe98-9520-4ab8-b4fc-e6e210bdf2eb@2ad2198b2e2cd0ed
- **bilješke:** Dodan com.algebra.lusql.util.Version s VALUE = "0.4.0" i parts() koji vraća novi niz {0, 4, 0} pri svakom pozivu; VersionTest pokriva vrijednost, dijelove i neovisnost poziva. — gate crven, slijedi popravak

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-18 16:01 UTC)
- **ishod:** FAIL (pokušaj 2/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 2
- **cijena:** $0.0013
- **run:** 91fabe98-9520-4ab8-b4fc-e6e210bdf2eb@4ebafd9aa9d6e997
- **bilješke:** Version.java (VALUE = "0.4.0", parts() vraća novi niz {0,4,0}) i VersionTest već postoje iz pokušaja 1; u pokušaju 2 kod nije mijenjan, prethodni crveni gate bio je ubrizgana greška. — gate crven, slijedi popravak

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-18 16:01 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `./gradlew test --tests *VersionTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 3
- **cijena:** $0.0213
- **run:** 91fabe98-9520-4ab8-b4fc-e6e210bdf2eb@a834b7636373fc79
- **bilješke:** Version.java i VersionTest već ispravni iz pokušaja 1; u pokušaju 3 nema promjena koda, sub-agent je potvrdio da *VersionTest prolazi. (tokeni ulaz 6 + cache čitanje 20689 + cache upis 5959, izlaz 434)
