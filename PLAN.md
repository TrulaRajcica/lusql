# PLAN.md — plan gradnje lusql

Generira ga harness iz `state/plan.json` (ne uređuje se ručno). Svaka promjena plana prolazi
ljudsko odobrenje i bilježi se u povijesti na dnu. Oznake: `[x]` gotovo, `[~]` u tijeku,
`[!]` blokirano (stop & report), `[ ]` čeka.

**Aktivna faza:** 1 (planning) · **verzija plana:** 1

## Faze

| Faza | Naziv | Ocjena | Gotovo kad… |
|---|---|---|---|
| 0 | Inicijalizacija projekta i scaffolding | — | Projekt se kompajlira (gradle build zelen), barem jedan test prolazi, REPL ispisuje banner i echo unosa, script mode (run --args=<datoteka>) ispisuje svaku nepraznu liniju datoteke. |
| 1 | Metadata / Catalog | — | Testovi cataloga prolaze; oblik tablice može se definirati, proširiti (ALTER ADD COLUMN samo na kraj), obrisati i upitati za metadata; neuspjeli DDL ostavlja catalog nepromijenjen. |
| 2 | Storage engine | — | Testovi storagea prolaze kroz sučelje; redovi se ispravno umeću/skeniraju/brišu/ažuriraju; RID-ovi ostaju valjani nakon brisanja u sredini tablice; stari redovi nakon ALTER ADD COLUMN čitaju novi stupac kao NULL. |
| 3 | Tokenizer i parser | — | Testovi tokenizera i parsera po naredbi + slučajevi neispravnog unosa prolaze (uključujući precedenciju a OR b AND c); gramatika podskupa dokumentirana. |
| 4 | Analyzer + Executor | Pass | Cijeli Pass suite zelen (unit testovi + golden skripta pass_tier.sql/.out pod gradle test); REPL demo svake Pass naredbe; WHERE propušta red samo na TRUE; neispravna naredba ne mijenja nijedan red. |
| 5 | Joinovi i multi-joinovi | 3 | Join test suite zelen; upiti nad dvije i više tablica vraćaju točne redove (NULL nikad ne spaja); golden skripta za razinu 3 prolazi; sve niže razine i dalje zelene. |
| 6 | Indeksi | 4 | Testovi ispravnosti indeksa (seq-scan i index scan daju iste rezultate nakon svake mutacije); benchmark pokazuje ubrzanje; plan ispis pokazuje korištenje indeksa; sve niže razine zelene. |
| 7 | Napredna staza (A: perzistencija ili B: UI) | 5 | A: kill-and-reload test (podaci i shema netaknuti) i load-strategy test (ograničena memorija, ispravno izbacivanje uz radni skup veći od poola) prolaze. B: live demo koji kroz UI izvršava SQL svih razina. Sve niže razine zelene. |
| 8 | Hardening i dokumentacija | — | Cijeli suite zelen (uključujući adversarial suite); dokumentacija potpuna; demo skripta izvršava razine Pass do 5. |

## Faza 0 — Inicijalizacija projekta i scaffolding

**Cilj:** Gradle projekt (Java 21, JUnit 5) s paketnim stablom com.algebra.lusql prema §03, jednim zelenim smoke testom, REPL-om koji ispisuje banner i vraća (echo) unos, te kosturom script modea za kasnije golden self-checkove.

### [x] S-001 — Gradle + Java 21 + JUnit 5 i paketno stablo

- **goal:** engine/ je samostalan Gradle projekt koji se kompajlira na Javi 21, ima JUnit 5 i paketno stablo com.algebra.lusql prema §03.
- **sub-agent · model:** build-agent · `claude-haiku-5-5` — Čista konfiguracija i scaffolding, potpuno specificirano; mehanički posao (CLAUDE.md: haiku).
- **files:** `engine/settings.gradle.kts`, `engine/build.gradle.kts`, `engine/.gitignore`, `engine/gradlew`, `engine/gradlew.bat`, `engine/gradle/wrapper/gradle-wrapper.properties`, `engine/gradle/wrapper/gradle-wrapper.jar`, `engine/src/main/java/com/algebra/lusql/catalog/package-info.java`, `engine/src/main/java/com/algebra/lusql/storage/package-info.java`, `engine/src/main/java/com/algebra/lusql/storage/persist/package-info.java`, `engine/src/main/java/com/algebra/lusql/index/package-info.java`, `engine/src/main/java/com/algebra/lusql/lexer/package-info.java`, `engine/src/main/java/com/algebra/lusql/parser/package-info.java`, `engine/src/main/java/com/algebra/lusql/analyzer/package-info.java`, `engine/src/main/java/com/algebra/lusql/planner/package-info.java`, `engine/src/main/java/com/algebra/lusql/executor/package-info.java`, `engine/src/main/java/com/algebra/lusql/engine/package-info.java`, `engine/src/main/java/com/algebra/lusql/cli/package-info.java`, `engine/src/main/java/com/algebra/lusql/ui/package-info.java`
- **interface:** settings.gradle.kts: rootProject.name = "lusql". build.gradle.kts: plugins { java; application }; group = "com.algebra"; version = "0.1.0"; repositories { mavenCentral() }; dependencies { testImplementation(platform("org.junit:junit-bom:5.11.4")); testImplementation("org.junit.jupiter:junit-jupiter"); testRuntimeOnly("org.junit.platform:junit-platform-launcher") } - bez ikakvih drugih ovisnosti; tasks.withType<JavaCompile> { options.release.set(21); options.encoding = "UTF-8" }; tasks.test { useJUnitPlatform() }; application { mainClass.set("com.algebra.lusql.cli.Main") } (klasu stvara S-003); tasks.named<JavaExec>("run") { standardInput = System.`in` }. Gradle wrapper verzije 8.14.3 generiran naredbom `gradle wrapper --gradle-version 8.14.3` u engine/ (ako gradle nije dostupan: STANI i prijavi, ne piši jar ručno). .gitignore: build/, .gradle/. Svaki package-info.java sadrži samo javadoc komentar s jednom rečenicom odgovornosti paketa iz §03 i deklaraciju paketa (npr. `package com.algebra.lusql.catalog;`).
- **depends on:** none
- **acceptance:** Gradle build u engine/ prolazi (kompilacija paketnog stabla na Javi 21, JUnit platforma konfigurirana); postoji svih 12 paketa iz §03. — `./gradlew build`
- **out of scope:** Bilo kakve klase osim package-info.java; testovi (S-002); REPL i Main (S-003); script mode (S-004); vanjske biblioteke osim JUnit 5; toolchain auto-download pluginovi.
- **fix budget:** 2 pokušaja / 10 min, zatim stop & report

### [x] S-002 — Smoke test i identitet projekta

- **goal:** Prvi zeleni test: korijenska klasa Lusql postoji i test je pokrenut kroz JUnit 5 platformu.
- **sub-agent · model:** test-agent · `claude-haiku-5-5` — Trivijalan smoke test i konstante; mehanički, potpuno specificirano.
- **files:** `engine/src/main/java/com/algebra/lusql/Lusql.java`, `engine/src/test/java/com/algebra/lusql/SmokeTest.java`
- **interface:** package com.algebra.lusql; public final class Lusql { public static final String NAME = "lusql"; public static final String VERSION = "0.1.0"; private Lusql() {} }. Test: class SmokeTest (JUnit 5) s metodama nameIsLusql() -> assertEquals("lusql", Lusql.NAME) i versionIsNotBlank() -> assertFalse(Lusql.VERSION.isBlank()).
- **depends on:** S-001
- **acceptance:** SmokeTest prolazi (2 testa zelena) pod gradle test; build i dalje zelen. — `./gradlew test --tests *SmokeTest`
- **out of scope:** Sučelja modula (StorageEngine, Catalog, Engine itd. definiraju se u svojim fazama); REPL; promjene build.gradle.kts.
- **fix budget:** 2 pokušaja / 10 min, zatim stop & report

### [x] S-003 — REPL: banner i echo

- **goal:** Interaktivni REPL ispisuje banner i vraća svaku nepraznu liniju unosa; .exit ili EOF završava petlju; nema enginea iza njega.
- **sub-agent · model:** ui-agent · `claude-sonnet-5-5` — Jednostavan IO, ali treba testabilan dizajn (ubrizgani ulaz/izlaz) i stabilan format ispisa za kasnije golden testove; sonnet prema tablici za većinu koraka.
- **files:** `engine/src/main/java/com/algebra/lusql/cli/Repl.java`, `engine/src/main/java/com/algebra/lusql/cli/Main.java`, `engine/src/test/java/com/algebra/lusql/cli/ReplTest.java`
- **interface:** package com.algebra.lusql.cli; public final class Repl { public static final String BANNER = "lusql — type SQL, .help for commands, .exit to quit"; public static final String PROMPT = "lusql> "; public Repl(java.io.BufferedReader in, java.io.PrintStream out); public void run() throws java.io.IOException; } Ponašanje run(): out.println(BANNER); zatim petlja: out.print(PROMPT); line = in.readLine(); ako je line == null ili line.strip().equals(".exit") -> izlaz iz petlje; ako je line.isBlank() -> nastavi; inače out.println(line.strip()). Nikad System.exit, iznimke se ne propuštaju za običan unos. public final class Main { public static void main(String[] args) throws java.io.IOException } - bez argumenata pokreće new Repl(new BufferedReader(new InputStreamReader(System.in, UTF_8)), System.out).run().
- **depends on:** S-001
- **acceptance:** ReplTest (ulaz iz StringReader, izlaz u ByteArrayOutputStream preko PrintStream s UTF-8): (1) prvi redak izlaza je točno BANNER; (2) unos "hello\n" -> izlaz sadrži redak "hello"; (3) prazne linije se ne vraćaju; (4) ".exit\nafter\n" -> "after" se ne pojavljuje; (5) EOF bez .exit završava run() normalno. — `./gradlew test --tests *ReplTest`
- **out of scope:** Parsiranje SQL-a, Engine fasada, meta-naredbe osim .exit (.tables/.schema/.plan/.help su kasnije faze), višelinijske naredbe s ';', script mode (S-004), JLine.
- **fix budget:** 2 pokušaja / 10 min, zatim stop & report

### [x] S-004 — Kostur script modea

- **goal:** Neinteraktivni način: run --args=<datoteka.sql> čita datoteku i ispisuje svaku nepraznu liniju (echo), kao temelj za golden self-checkove od faze 4.
- **sub-agent · model:** ui-agent · `claude-sonnet-5-5` — Mala ali bitna infrastruktura za kasnije golden testove; treba čist, deterministički ispis i obradu greške bez rušenja - sonnet.
- **files:** `engine/src/main/java/com/algebra/lusql/cli/ScriptRunner.java`, `engine/src/main/java/com/algebra/lusql/cli/Main.java`, `engine/src/test/java/com/algebra/lusql/cli/ScriptRunnerTest.java`
- **interface:** package com.algebra.lusql.cli; public final class ScriptRunner { private ScriptRunner() {} public static String runScript(String script); } - za svaku liniju skripte (razdvajanje po \R) koja nije prazna nakon strip(): dodaj line.strip() + "\n" u rezultat; prazna skripta -> "". Main: dodaje public static int run(String[] args, java.io.InputStream in, java.io.PrintStream out) throws java.io.IOException: args.length == 0 -> REPL kao u S-003, vraća 0; args.length == 1 -> čita datoteku Files.readString(Path.of(args[0]), UTF_8) i out.print(ScriptRunner.runScript(sadržaj)), vraća 0; datoteka ne postoji/nečitljiva -> out.println("error: cannot read file: " + args[0]), vraća 1; više od 1 argumenta -> out.println("usage: lusql [script.sql]"), vraća 2. main(args) poziva run(args, System.in, System.out) i System.exit(code) samo ako je code != 0.
- **depends on:** S-003
- **acceptance:** ScriptRunnerTest: (1) runScript("a\n\n  b  \n") == "a\nb\n"; (2) runScript("") == ""; (3) Main.run s @TempDir datotekom ("SELECT 1;\nx") ispisuje točno "SELECT 1;\nx\n" i vraća 0; (4) nepostojeća datoteka -> ispis počinje s "error: cannot read file:" i vraća 1; (5) dva argumenta -> vraća 2. ReplTest iz S-003 i dalje zelen. — `./gradlew test --tests *ScriptRunnerTest`
- **out of scope:** Razdvajanje naredbi po ';' i izvršavanje SQL-a (faza 4, kada ScriptRunner dobiva Engine); golden .sql/.out datoteke (S-406); promjene ponašanja Repl klase; promjene build.gradle.kts.
- **fix budget:** 2 pokušaja / 10 min, zatim stop & report


## Povijest plana

| Verzija | Promjena | Odobrio | Model | Run | Vrijeme |
|---|---|---|---|---|---|
| 1 | Prvi plan: faze 0–8 i koraci S-001..S-004 za fazu 0. | čovjek (potvrda u Claude Codeu) | claude-opus-5-5 | claude-code | 2026-12-14T14:58:32+00:00 |
