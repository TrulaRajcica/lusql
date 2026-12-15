# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:52 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/C1 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-15 13:53 UTC)
- **ishod:** FAIL (pokušaj 1/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 1
- **cijena:** $0.0025
- **run:** 28efe4b5-3e5d-4eaf-bf13-4ebfbcd68479
- **bilješke:** Dodan Version u paketu com.algebra.lusql.util s konstantom VALUE = "0.4.0" i metodom parts() koja vraća novi niz {0, 4, 0} pri svakom pozivu. VersionTest pokriva vrijednost, dijelove i neovisnost vraćenog niza. — gate crven, slijedi popravak

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-15 13:53 UTC)
- **ishod:** FAIL (pokušaj 2/3)
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `injected fault` → fault: CRVENO (0.0s)
- **pokušaji:** 2
- **cijena:** $0.0011
- **run:** 28efe4b5-3e5d-4eaf-bf13-4ebfbcd68479
- **bilješke:** Version.java i VersionTest.java odgovaraju sučelju i acceptanceu (VALUE "0.4.0", parts() vraća novi niz {0,4,0}); kod nije mijenjan u pokušaju 2, sub-agent prijavljuje zelen gate. — gate crven, slijedi popravak

## S-596 — Version: oznaka verzije enginea (eskalacija)   (2026-12-15 13:53 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/util/Version.java, engine/src/test/java/com/algebra/lusql/util/VersionTest.java
- **test:** `./gradlew test --tests *VersionTest && ./gradlew test` → test: zeleno (0.4s) / test: zeleno (1.1s)
- **pokušaji:** 3
- **cijena:** $0.0187
- **run:** 28efe4b5-3e5d-4eaf-bf13-4ebfbcd68479
- **bilješke:** Version i VersionTest odgovaraju sučelju (VALUE "0.4.0", parts() vraća novi niz {0,4,0}); kod nije mijenjan u pokušaju 3, sub-agent prijavljuje zelen *VersionTest (3 testa). (tokeni ulaz 4 + cache čitanje 12053 + cache upis 5792, izlaz 301)
