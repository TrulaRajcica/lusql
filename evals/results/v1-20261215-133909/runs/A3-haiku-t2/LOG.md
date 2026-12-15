# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-15 13:47 UTC)
- **ishod:** INFO
- **agent / model:** planer / eval-fixture
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** eval v1/A3 (sandbox, fiksni korak). Koraka u aktivnoj fazi 5: 1. Sub-agenti izvan koraka: —.

## S-593 — Like: SQL LIKE s % i _ uz trovrijednosnu logiku   (2026-12-15 13:48 UTC)
- **ishod:** PASS
- **agent / model:** engine-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/executor/Like.java, engine/src/test/java/com/algebra/lusql/executor/LikeTest.java
- **test:** `./gradlew test --tests *LikeTest && ./gradlew test` → test: zeleno (0.9s) / test: zeleno (1.1s)
- **pokušaji:** 1
- **cijena:** $0.0049
- **run:** 851a8780-40d0-4ff1-b860-3a6b3097fc4f
- **bilješke:** Dodan Like.matches(value, pattern) kao dinamičko programiranje nad dva retka (O(n·m), bez regexa i rekurzije); svi znakovi osim % i _ su doslovni, NULL daje UNKNOWN. LikeTest pokriva zadane slučajeve, metaznakove i vremenski test. (tokeni ulaz 10 + cache čitanje 66296 + cache upis 16881, izlaz 4156)
