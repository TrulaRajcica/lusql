# LOG.md — dnevnik gradnje lusql

Append-only. Piše ga harness nakon svakog koraka; ne uređuje se ručno.

## PLAN — Plan v1 odobren   (2026-12-14 14:58 UTC)
- **ishod:** INFO
- **agent / model:** planer / claude-opus-5-5
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** Prvi plan: faze 0–8 i koraci S-001..S-004 za fazu 0.. Koraka u aktivnoj fazi 0: 4.

## S-001 — Gradle + Java 21 + JUnit 5 i paketno stablo   (2026-12-14 15:00 UTC)
- **ishod:** PASS
- **agent / model:** build-agent / claude-haiku-5-5
- **promijenjeno:** engine/settings.gradle.kts, engine/build.gradle.kts, engine/.gitignore, engine/gradlew, engine/gradlew.bat, engine/gradle/wrapper/gradle-wrapper.properties, engine/gradle/wrapper/gradle-wrapper.jar, engine/src/main/java/com/algebra/lusql/catalog/package-info.java, engine/src/main/java/com/algebra/lusql/storage/package-info.java, engine/src/main/java/com/algebra/lusql/storage/persist/package-info.java, engine/src/main/java/com/algebra/lusql/index/package-info.java, engine/src/main/java/com/algebra/lusql/lexer/package-info.java, engine/src/main/java/com/algebra/lusql/parser/package-info.java, engine/src/main/java/com/algebra/lusql/analyzer/package-info.java, engine/src/main/java/com/algebra/lusql/planner/package-info.java, engine/src/main/java/com/algebra/lusql/executor/package-info.java, engine/src/main/java/com/algebra/lusql/engine/package-info.java, engine/src/main/java/com/algebra/lusql/cli/package-info.java, engine/src/main/java/com/algebra/lusql/ui/package-info.java
- **test:** `./gradlew build` → build: zeleno (0.5s)
- **pokušaji:** 1
- **cijena:** $0.0088
- **run:** 7a27ad26-4be0-40b9-aea0-53a561cedd37
- **bilješke:** Gradle projekt u engine/ postavljen (Java release 21, JUnit 5 BOM 5.11.4, application mainClass com.algebra.lusql.cli.Main, .gitignore), wrapper generiran alatom run_gradle wrapper (Gradle 9.9.3 umjesto 8.14.3 — alat ne prima verziju), 12 paketa iz §03 s package-info.java. (tokeni ulaz/izlaz: 22/6147)

## ODSTUPANJE — S-001: Gradle wrapper 9.9.3 umjesto 8.14.3   (2026-12-14 15:00 UTC)
- **ishod:** INFO
- **agent / model:** orkestrator / —
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** Alat run_gradle "wrapper" ne prima --gradle-version, pa je wrapper generiran s Gradle 9.9.3 (distributionUrl gradle-9.9.3-bin.zip). Plan traži 8.14.3. Build je zelen. Sub-agent nije ručno mijenjao properties ni jar. Čeka ljudsku odluku: prihvatiti 9.9.3 ili doraditi alat da prima verziju pa ponovno generirati wrapper.

## ODLUKA — Prihvaćen Gradle 9.9.3   (2026-12-14 15:02 UTC)
- **ishod:** INFO
- **agent / model:** orkestrator / —
- **promijenjeno:** —
- **test:** —
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** Čovjek je prihvatio Gradle wrapper 9.9.3 (umjesto 8.14.3 iz S-001). Wrapper se ne generira ponovno, alat run_gradle se ne mijenja. Ovim je zatvoreno ODSTUPANJE iz S-001.

## S-002 — Smoke test i identitet projekta   (2026-12-14 15:03 UTC)
- **ishod:** PASS
- **agent / model:** test-agent / claude-haiku-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/Lusql.java, engine/src/test/java/com/algebra/lusql/SmokeTest.java
- **test:** `./gradlew test --tests *SmokeTest && ./gradlew test` → test: zeleno (0.8s) / test: zeleno (0.8s)
- **pokušaji:** 1
- **cijena:** $0.0030
- **run:** 7a27ad26-4be0-40b9-aea0-53a561cedd37
- **bilješke:** Napisana korijenska klasa Lusql (NAME, VERSION, privatni konstruktor) i SmokeTest s testovima nameIsLusql i versionIsNotBlank. (tokeni ulaz/izlaz: 14/1452)

## S-003 — REPL: banner i echo   (2026-12-14 15:03 UTC)
- **ishod:** PASS
- **agent / model:** ui-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/cli/Repl.java, engine/src/main/java/com/algebra/lusql/cli/Main.java, engine/src/test/java/com/algebra/lusql/cli/ReplTest.java
- **test:** `./gradlew test --tests *ReplTest && ./gradlew test` → test: zeleno (0.5s) / test: zeleno (0.8s)
- **pokušaji:** 1
- **cijena:** $0.0655
- **run:** 7a27ad26-4be0-40b9-aea0-53a561cedd37
- **bilješke:** Dodan Repl (banner, prompt, echo nepraznih linija, izlaz na .exit/EOF) i Main nad System.in/out; ReplTest pokriva 5 acceptance slučajeva (echo redak je "lusql> hello" jer prompt nema novi red, test provjerava endsWith). (tokeni ulaz/izlaz: 10/2305)

## S-004 — Kostur script modea   (2026-12-14 15:04 UTC)
- **ishod:** PASS
- **agent / model:** ui-agent / claude-sonnet-5-5
- **promijenjeno:** engine/src/main/java/com/algebra/lusql/cli/ScriptRunner.java, engine/src/main/java/com/algebra/lusql/cli/Main.java, engine/src/test/java/com/algebra/lusql/cli/ScriptRunnerTest.java
- **test:** `./gradlew test --tests *ScriptRunnerTest && ./gradlew test` → test: zeleno (0.8s) / test: zeleno (0.8s)
- **pokušaji:** 1
- **cijena:** $0.0552
- **run:** 7a27ad26-4be0-40b9-aea0-53a561cedd37
- **bilješke:** Dodan ScriptRunner.runScript (echo nepraznih linija, strip) i Main.run(args, in, out) s granama REPL/skripta/greška/usage; main zove System.exit samo za code != 0; ScriptRunnerTest s 5 acceptance slučajeva. (tokeni ulaz/izlaz: 10/2467)

## FAZA 0 — Faza zelena i zatvorena   (2026-12-14 15:06 UTC)
- **ishod:** INFO
- **agent / model:** orkestrator / —
- **promijenjeno:** —
- **test:** `./gradlew build` → zeleno (0.5s)
- **pokušaji:** 0
- **cijena:** $0.0000
- **run:** —
- **bilješke:** zatvoreno uz ljudsko odobrenje; sljedeća faza: 1
