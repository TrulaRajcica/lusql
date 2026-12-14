# PLAN.md — plan gradnje lusql

Generira ga harness iz `state/plan.json` (ne uređuje se ručno). Svaka promjena plana prolazi
ljudsko odobrenje i bilježi se u povijesti na dnu. Oznake: `[x]` gotovo, `[~]` u tijeku,
`[!]` blokirano (stop & report), `[ ]` čeka.

**Aktivna faza:** 2 (planning) · **verzija plana:** 3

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


## Faza 1 — Metadata / Catalog

**Cilj:** Catalog opisuje tablice (stupci, tipovi, nullable, definicije indeksa) bez podataka; sustav tipova s NULL-om. Verificira se isključivo kroz Java API (parser još ne postoji).

### [x] S-101 — Type enum: carrier i accepts, NULL za svaki tip

- **goal:** Postoji zatvoren enum Type u kojem je svaki SQL tip mapiran na Java carrier, a NULL je prihvatljiva vrijednost za svaki tip.
- **sub-agent · model:** storage-agent · `claude-haiku-5-5` — Mehanički, potpuno specificiran enum s dvije metode (spec §07 S-101: Haiku, mechanical; CLAUDE.md: haiku).
- **files:** `engine/src/main/java/com/algebra/lusql/catalog/Type.java`, `engine/src/test/java/com/algebra/lusql/catalog/TypeTest.java`
- **interface:** package com.algebra.lusql.catalog; public enum Type { INTEGER, BIGINT, TEXT, BOOLEAN; public Class<?> carrier(); public boolean accepts(Object value); } carrier(): INTEGER -> Long.class, BIGINT -> Long.class, TEXT -> String.class, BOOLEAN -> Boolean.class. accepts(value): value == null -> true (NULL je dopušten za svaki tip; nullability provjerava Column/kasniji slojevi); inače carrier().isInstance(value). Nema implicitne koercije: INTEGER.accepts(Integer.valueOf(1)) == false, INTEGER.accepts("1") == false. Nema drugih javnih metoda ni konstanti.
- **depends on:** S-001
- **acceptance:** TypeTest (JUnit 5): (1) carrier() za sva 4 tipa točno kao u sučelju; (2) za svaki Type.values() accepts(null) == true; (3) INTEGER.accepts(1L), BIGINT.accepts(5L), TEXT.accepts("x"), BOOLEAN.accepts(true) su true; (4) INTEGER.accepts(1) (Integer), INTEGER.accepts("1"), TEXT.accepts(1L), BOOLEAN.accepts("true"), BIGINT.accepts(1.0) su false; (5) Type.values().length == 4. SmokeTest, ReplTest, ScriptRunnerTest i dalje zeleni. — `./gradlew test --tests *TypeTest`
- **out of scope:** Koercija i usporedba vrijednosti, trovrijednosna logika (Bool3, faza 4), parsiranje imena tipova i alias VARCHAR/fromName (faza 3), DOUBLE, Column/TableSchema/Catalog (S-102..S-105), promjene build.gradle.kts i cli paketa.
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report

### [x] S-102 — CatalogException, Column i TableSchema s indexOf

- **goal:** Nepromjenjivi zapisi Column i TableSchema opisuju oblik tablice; redoslijed stupaca određuje poziciju (slot), a neispravna shema se odbija pri konstrukciji jedinstvenom iznimkom cataloga.
- **sub-agent · model:** storage-agent · `claude-sonnet-5-5` — Uobičajen catalog posao s validacijom i obrambenim kopiranjem (spec §07 S-102: Sonnet; CLAUDE.md: većina koraka).
- **files:** `engine/src/main/java/com/algebra/lusql/catalog/CatalogException.java`, `engine/src/main/java/com/algebra/lusql/catalog/Column.java`, `engine/src/main/java/com/algebra/lusql/catalog/TableSchema.java`, `engine/src/test/java/com/algebra/lusql/catalog/TableSchemaTest.java`
- **interface:** package com.algebra.lusql.catalog. (a) public final class CatalogException extends RuntimeException { public enum Kind { TABLE_EXISTS, NO_SUCH_TABLE, DUPLICATE_COLUMN, NO_SUCH_COLUMN, INVALID_SCHEMA } public CatalogException(Kind kind, String message); public Kind kind(); } getMessage() vraća message točno. Formati poruka koje koriste svi koraci faze 1: TABLE_EXISTS "table already exists: <t>", NO_SUCH_TABLE "no such table: <t>", DUPLICATE_COLUMN "duplicate column: <c>", NO_SUCH_COLUMN "no such column: <c>", INVALID_SCHEMA "invalid schema: <razlog>". (b) public record Column(String name, Type type, boolean nullable) - compact konstruktor: Objects.requireNonNull(name), Objects.requireNonNull(type); name.isBlank() -> IllegalArgumentException. Ime se ne mijenja (bez strip/lowercase). (c) public record TableSchema(String name, List<Column> columns) - compact konstruktor: requireNonNull(name), requireNonNull(columns); name.isBlank() -> CatalogException(INVALID_SCHEMA, "invalid schema: blank table name"); columns.isEmpty() -> CatalogException(INVALID_SCHEMA, "invalid schema: table <name> has no columns"); null element -> NullPointerException; dva stupca s istim imenom (equals, case-sensitive) -> CatalogException(DUPLICATE_COLUMN, "duplicate column: <c>"); columns = List.copyOf(columns). Metode: public int indexOf(String column) - pozicija 0..n-1 ili CatalogException(NO_SUCH_COLUMN, "no such column: <column>"); public boolean hasColumn(String column); public Column column(String column) - isto bacanje kao indexOf; public int arity() - columns.size(); public List<String> columnNames() - nepromjenjiva lista imena u redoslijedu stupaca. Usporedba imena isključivo preko equals().
- **depends on:** S-101
- **acceptance:** TableSchemaTest: (1) TableSchema("t", [a INTEGER, b TEXT]) -> arity()==2, indexOf("a")==0, indexOf("b")==1, columnNames()==["a","b"], column("b").type()==TEXT; (2) indexOf("x") baca CatalogException s kind()==NO_SUCH_COLUMN i porukom "no such column: x"; (3) dupli stupac "a" -> DUPLICATE_COLUMN, poruka "duplicate column: a"; (4) prazna lista stupaca i prazno/blank ime tablice -> INVALID_SCHEMA; (5) columns() je nepromjenjiv (add baca UnsupportedOperationException) i naknadna promjena izvorne liste ne mijenja shemu; (6) Column s blank imenom -> IllegalArgumentException, s null tipom -> NullPointerException; (7) imena su case-sensitive: hasColumn("A") == false za stupac "a"; (8) dvije sheme istog sadržaja su equals(). TypeTest i niži testovi i dalje zeleni. — `./gradlew test --tests *TableSchemaTest`
- **out of scope:** Catalog klasa (S-103), drop (S-104), withColumn/ALTER (S-105), definicije indeksa (faza 6), ograničenja osim nullable (PRIMARY KEY, UNIQUE, DEFAULT), redovi i storage (faza 2), case-insensitive razrješavanje imena, promjene Type.java.
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report

### [x] S-103 — Catalog: create/get/exists/tables, odbijanje duplikata

- **goal:** Catalog preslikava ime tablice u TableSchema, odbija dupli CREATE bez ikakve promjene stanja i može se upitati za metadata u determinističkom redoslijedu.
- **sub-agent · model:** storage-agent · `claude-sonnet-5-5` — Standardan catalog posao s atomskom validacijom prije mutacije (spec §07 S-103: Sonnet).
- **files:** `engine/src/main/java/com/algebra/lusql/catalog/Catalog.java`, `engine/src/test/java/com/algebra/lusql/catalog/CatalogTest.java`
- **interface:** package com.algebra.lusql.catalog; public final class Catalog { public Catalog(); public void create(TableSchema schema); public TableSchema get(String name); public boolean exists(String name); public List<TableSchema> tables(); public List<String> tableNames(); } Interno: private final Map<String, TableSchema> tables = new LinkedHashMap<>() (redoslijed stvaranja). create(schema): Objects.requireNonNull(schema); ako ime već postoji -> CatalogException(TABLE_EXISTS, "table already exists: <name>") i mapa se NE dira (provjera prije put); inače put. get(name): nepostojeće -> CatalogException(NO_SUCH_TABLE, "no such table: <name>"). exists(name): containsKey. tables()/tableNames(): List.copyOf u redoslijedu stvaranja. Imena tablica case-sensitive, uspoređena preko equals() (ključ mape). Nema System.out ispisa.
- **depends on:** S-102
- **acceptance:** CatalogTest: (1) create(t) pa get("t") vraća shemu jednaku (equals) predanoj, exists("t")==true; (2) get("nope") baca CatalogException kind NO_SUCH_TABLE, poruka "no such table: nope"; exists("nope")==false; (3) atomicnost: drugi create istog imena s DRUGAČIJIM stupcima baca TABLE_EXISTS s porukom "table already exists: t", a get("t") i dalje vraća izvornu shemu i tables().size() je nepromijenjen; (4) tri tablice -> tableNames() u redoslijedu stvaranja; tables() i tableNames() su nepromjenjivi (UnsupportedOperationException); (5) prazan Catalog -> tables() prazna; (6) create(null) -> NullPointerException i catalog ostaje prazan. TypeTest, TableSchemaTest i niži testovi zeleni. — `./gradlew test --tests *CatalogTest`
- **out of scope:** drop (S-104), addColumn/ALTER (S-105), definicije indeksa (faza 6), perzistencija cataloga (faza 7), storage i redovi (faza 2), SQL/parser, thread-safety, promjene TableSchema/Column/Type.
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report

### [x] S-104 — DROP TABLE uklanja shemu

- **goal:** Catalog.drop uklanja shemu tablice; nepostojeća tablica daje grešku bez promjene stanja, a ime se nakon dropa može ponovno iskoristiti.
- **sub-agent · model:** storage-agent · `claude-sonnet-5-5` — Mala promjena cataloga s provjerom atomičnosti (spec §07 S-104: Sonnet).
- **files:** `engine/src/main/java/com/algebra/lusql/catalog/Catalog.java`, `engine/src/test/java/com/algebra/lusql/catalog/CatalogDropTest.java`
- **interface:** Catalog dodaje: public void drop(String name). Ako tablica ne postoji -> CatalogException(NO_SUCH_TABLE, "no such table: <name>") i catalog nepromijenjen; inače ukloni unos iz mape. Redoslijed preostalih tablica (LinkedHashMap) ostaje očuvan. Postojeće metode iz S-103 se ne mijenjaju.
- **depends on:** S-103
- **acceptance:** CatalogDropTest: (1) create t, drop("t") -> get("t") baca NO_SUCH_TABLE, exists("t")==false, tableNames() ne sadrži "t"; (2) drop("nope") baca NO_SUCH_TABLE s porukom "no such table: nope", postojeće tablice netaknute; (3) drop t pa create t s drugačijim stupcima -> get("t") vraća novu shemu; (4) od tri tablice a,b,c drop b -> tableNames()==[a,c]; (5) drugi drop iste tablice baca NO_SUCH_TABLE. CatalogTest, TableSchemaTest, TypeTest i niži testovi zeleni. — `./gradlew test --tests *CatalogDropTest`
- **out of scope:** DROP TABLE IF EXISTS (odluka parsera/executora u fazama 3-4), brisanje redova u storageu (faza 2/4), indeksi (faza 6), ALTER (S-105), mijenjanje CatalogTest.java.
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report

### [x] S-105 — ALTER TABLE ADD COLUMN (samo dodavanje na kraj)

- **goal:** Tablici se može dodati stupac isključivo na kraj: arity raste, pozicije postojećih stupaca ostaju iste, a neuspjeli ALTER ostavlja catalog nepromijenjen.
- **sub-agent · model:** storage-agent · `claude-sonnet-5-5` — Catalog posao s tihom zamkom redoslijeda stupaca i atomičnosti, ali uske površine (spec §07 S-105: Sonnet).
- **files:** `engine/src/main/java/com/algebra/lusql/catalog/TableSchema.java`, `engine/src/main/java/com/algebra/lusql/catalog/Catalog.java`, `engine/src/test/java/com/algebra/lusql/catalog/CatalogAlterTest.java`
- **interface:** TableSchema dodaje: public TableSchema withColumn(Column column) - vraća NOVU TableSchema(name, postojeći stupci + column na KRAJU); this se ne mijenja; duplikat imena -> CatalogException(DUPLICATE_COLUMN, "duplicate column: <c>") (kroz postojeći compact konstruktor). Catalog dodaje: public TableSchema addColumn(String table, Column column) - Objects.requireNonNull(column); tablica ne postoji -> CatalogException(NO_SUCH_TABLE, "no such table: <table>"); column.nullable()==false -> CatalogException(INVALID_SCHEMA, "invalid schema: added column <c> must be nullable") jer postojeći redovi novi stupac čitaju kao NULL (odluka: pad NULL-om na čitanju, provodi storage u fazi 2); duplikat imena -> DUPLICATE_COLUMN. Sve validacije i izgradnja nove sheme PRIJE zamjene u mapi; tek na uspjeh tables.put(table, nova) (postojeći ključ u LinkedHashMap zadržava poredak) i vraća novu shemu. Nema insert-at-position ni preuređivanja.
- **depends on:** S-104
- **acceptance:** CatalogAlterTest: (1) t(a INTEGER, b TEXT) + addColumn("t", c BOOLEAN nullable) -> get("t").arity()==3, columnNames()==[a,b,c], indexOf("a")==0, indexOf("b")==1, indexOf("c")==2; (2) referenca na TableSchema dohvaćena prije ALTER-a i dalje ima arity 2 (nepromjenjivost); (3) addColumn s postojećim imenom -> DUPLICATE_COLUMN, get("t") equals izvornoj shemi; (4) addColumn na nepostojeću tablicu -> NO_SUCH_TABLE, tableNames() nepromijenjen; (5) non-nullable stupac -> INVALID_SCHEMA, shema nepromijenjena; (6) dva uzastopna ALTER-a (c pa d) -> [a,b,c,d]; (7) tableNames() redoslijed nepromijenjen nakon ALTER-a srednje tablice; (8) withColumn izravno: izvorna shema nepromijenjena, nova ima stupac na kraju. Svi testovi faze 0 i 1 (TypeTest, TableSchemaTest, CatalogTest, CatalogDropTest) zeleni. — `./gradlew test --tests *CatalogAlterTest`
- **out of scope:** DROP COLUMN, RENAME, umetanje stupca na zadanu poziciju, DEFAULT vrijednosti, NOT NULL stupci uz ALTER, popunjavanje starih redova NULL-om u storageu (faza 2), invalidacija vezanih planova (faza 4), indeksi (faza 6), perzistencija (faza 7), mijenjanje postojećih testova.
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report

### [x] S-106 — Test štiti točnu poruku za non-nullable ALTER ADD COLUMN

- **goal:** Ljudska odluka o poruci 'invalid schema: added column <c> must be nullable' zaštićena je testom: ALTER s NOT NULL stupcem baca INVALID_SCHEMA s točno tom porukom, a catalog ostaje nepromijenjen. Samo pojačanje testova, bez promjene produkcijskog koda.
- **sub-agent · model:** test-agent · `claude-haiku-5-5` — Mehanički posao: jedna nova testna datoteka s assertEquals na getMessage(); ponašanje je već implementirano i specificirano u S-105, nema dizajnerskih odluka.
- **files:** `engine/src/test/java/com/algebra/lusql/catalog/CatalogAlterMessageTest.java`
- **interface:** Nova testna klasa (bez produkcijskog sučelja): package com.algebra.lusql.catalog; class CatalogAlterMessageTest (JUnit 5, package-private). Koristi postojeće sučelje iz S-101..S-105 bez izmjena: new Catalog(); Catalog.create(TableSchema); Catalog.addColumn(String table, Column column); Catalog.get(String); Catalog.tableNames(); new TableSchema(String, List<Column>); new Column(String name, Type type, boolean nullable); CatalogException.kind() -> CatalogException.Kind.INVALID_SCHEMA; CatalogException.getMessage(). Očekivana poruka je točno "invalid schema: added column " + <ime stupca> + " must be nullable" (odluka iz LOG.md, implementirana u Catalog.addColumn).
- **depends on:** S-105
- **acceptance:** CatalogAlterMessageTest: (1) t(a INTEGER NOT NULL, b TEXT nullable) + addColumn("t", Column("c", INTEGER, false)) -> CatalogException s kind()==INVALID_SCHEMA i getMessage() assertEquals točno "invalid schema: added column c must be nullable"; nakon toga get("t") equals izvornoj shemi i tableNames()==[t]; (2) isto s drugim imenom stupca ("zz", tip TEXT, nullable=false) -> kind()==INVALID_SCHEMA i getMessage() assertEquals točno "invalid schema: added column zz must be nullable" (dokazuje da poruka nosi ime dodanog stupca, a ne fiksni tekst), shema nepromijenjena. Usporedba poruke isključivo assertEquals (ne contains/startsWith/regex). Postojeći CatalogAlterTest ostaje netaknut i zelen, kao i TypeTest, TableSchemaTest, CatalogTest i CatalogDropTest. — `./gradlew test --tests *CatalogAlter*`
- **out of scope:** Bilo kakva izmjena produkcijskog koda (Catalog.java, TableSchema.java, Column.java, Type.java, CatalogException.java); bilo kakva izmjena, brisanje ili slabljenje postojećih testova, uključujući CatalogAlterTest.java (test nonNullableRejected ostaje kakav jest); provjere poruka za DUPLICATE_COLUMN i NO_SUCH_TABLE; redoslijed provjera (non-nullable naspram duplikata); nova ponašanja (DEFAULT, NOT NULL uz ALTER, DROP/RENAME COLUMN); storage (faza 2).
- **fix budget:** 3 pokušaja / 15 min, zatim stop & report


## Povijest plana

| Verzija | Promjena | Odobrio | Model | Run | Vrijeme |
|---|---|---|---|---|---|
| 1 | Prvi plan: faze 0–8 i koraci S-001..S-004 za fazu 0. | čovjek (potvrda u Claude Codeu) | claude-opus-5-5 | claude-code | 2026-12-14T14:58:32+00:00 |
| 2 | Dodani koraci faze 1 (S-101..S-105): Type, Column/TableSchema, Catalog create/get, drop, ALTER ADD COLUMN. | čovjek (potvrda u Claude Codeu) | claude-opus-5-5 | claude-code | 2026-12-14T15:20:30+00:00 |
| 3 | Dodan korak S-106 (faza 1): nova testna datoteka štiti točnu poruku za non-nullable ALTER ADD COLUMN, kao popravak nalaza recenzije. | čovjek (potvrda u Claude Codeu) | claude-opus-5-5 | claude-code | 2026-12-14T15:32:33+00:00 |
