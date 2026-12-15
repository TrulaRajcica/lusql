# lusql — SQL engine

lusql je SQL engine napisan od nule u Javi 21. Podržava podskup SQL-a opisan u
[docs/GRAMMAR.md](docs/GRAMMAR.md): DDL (`CREATE TABLE`, `DROP TABLE`, `ALTER TABLE ... ADD COLUMN`,
`CREATE INDEX ... USING HASH|BTREE`), DML (`INSERT`, `SELECT` s `[INNER] JOIN`, `UPDATE`, `DELETE`) i
trovrijednosnu logiku NULL-a. Paket je `com.algebra.lusql`.

## Zahtjevi

- Java 21 (JDK). Projekt se kompajlira s `options.release = 21` (vidi `build.gradle.kts`).
- Gradle wrapper, koji dolazi u repozitoriju kao `./gradlew` u mapi `engine/`. Gradle se ne instalira posebno.
  Prvo pokretanje treba mrežu, jer se JUnit 5 povlači iz Maven Central.

## Izgradnja i testovi

Sve naredbe pokreću se iz mape `engine/`:

```
./gradlew build                 # kompajliranje, svi testovi i jar
./gradlew test                  # samo testovi
./gradlew installDist           # instalira pokretljivu verziju u build/install/lusql/
```

Nakon `installDist` naredba se nalazi u `build/install/lusql/bin/lusql`. Ostatak ovog dokumenta
koristi tu putanju.

## Pokretanje

Engine ima četiri načina rada.

- **REPL** (bez argumenata): `build/install/lusql/bin/lusql`. Upisujete SQL, a naredba se izvršava kad
  završi s `;`. Redak koji počinje točkom je meta-naredba. Izlaz iz REPL-a je `.exit` ili kraj ulaza (Ctrl-D).
- **Script mode**: `build/install/lusql/bin/lusql <skripta.sql>`. Datoteka se čita kao UTF-8, naredbe se
  izvršavaju redom, a rezultati se ispisuju na standardni izlaz. Greška u jednoj naredbi ispisuje se kao
  `error: ...` i izvršavanje se nastavlja. Ako datoteka ne postoji, ispisuje se `error: cannot read file`
  i izlazni kod je 1.
- **Perzistentni način rada**: `build/install/lusql/bin/lusql --data <dir>` otvara REPL nad direktorijem
  `<dir>` u kojem se podaci čuvaju na disku. Ako je dodana i skripta, to je `lusql --data <dir> <skripta.sql>`.
  Podaci i indeksi ostaju u direktoriju između pokretanja (vidi [docs/PERSISTENCE.md](docs/PERSISTENCE.md)).
- **Pogrešan broj argumenata** ispisuje `usage: lusql [--data <dir>] [script.sql]` i izlazni kod 2.

Meta-naredbe (samo u REPL-u, osim `.plan`):

- `.help` ispisuje popis naredbi.
- `.tables` ispisuje imena tablica.
- `.schema <table>` ispisuje definiciju tablice.
- `.plan <select>` ispisuje plan upita bez izvršavanja. Radi i u script modeu.
- `.stats` ispisuje statistiku buffer poola.
- `.exit` izlazi iz REPL-a.

Pun opis meta-naredbi i njihova ograničenja nalazi se u [docs/GRAMMAR.md](docs/GRAMMAR.md).

## Razine

Demo datoteke su u mapi `demo/`. Pokreću se iz mape `engine/` nakon `installDist`. Svaka razina ima golden
test koji pokriva ono što demo pokazuje, pa se ponašanje ne može promijeniti nezamijećeno.

- **Pass**: `build/install/lusql/bin/lusql demo/1_pass.sql`. Pokazuje DDL i DML bez indeksa
  (`CREATE`, `DROP` i `ALTER TABLE`, `INSERT`, `SELECT`, `UPDATE`, `DELETE`), trovrijednosnu logiku NULL-a
  (`= NULL` ne prolazi, `IS NULL` prolazi) i greške nakon kojih se izvršavanje nastavlja. Golden test:
  `pass_tier` (`src/test/sql/pass_tier.sql` i `pass_tier.out`, `PassTierGoldenTest`).
- **3 (join)**: `build/install/lusql/bin/lusql demo/2_join.sql`. Pokazuje spajanje dviju i triju tablica,
  to da se NULL ne spaja i da se dvosmislen stupac prijavi kao greška. Golden test: `join_tier`
  (`src/test/sql/join_tier.sql` i `join_tier.out`, `JoinTierGoldenTest`).
- **4 (indeksi)**: `build/install/lusql/bin/lusql demo/3_index.sql`. Pokazuje `HASH` i `BTREE` indekse.
  Nakon `.plan` upita vidi se `IndexScan` umjesto `SeqScan`, a rezultati su isti kao bez indeksa. Golden test:
  `index_tier` (`src/test/sql/index_tier.sql` i `index_tier.out`, `IndexTierGoldenTest`).
- **5 (perzistencija)**: dva pokretanja s istim `--data` direktorijem. Prvo pokretanje zapisuje tablicu,
  redove i `BTREE` indeks, a drugo ih čita nakon ponovnog pokretanja i nastavlja raditi s njima:

  ```
  build/install/lusql/bin/lusql --data build/demo-db demo/4_persist_write.sql
  build/install/lusql/bin/lusql --data build/demo-db demo/5_persist_read.sql
  ```

  Prvo pokretanje je `demo/4_persist_write.sql`, a drugo `demo/5_persist_read.sql`. Ako `build/demo-db`
  već postoji iz prijašnjeg pokretanja, prvo ga obrišite (`rm -rf build/demo-db`), inače prva skripta
  prijavljuje greške za tablice koje već postoje. Golden testovi koji štite ovu razinu su
  `KillAndReloadTest` (podaci i indeks preživljavaju prekid procesa i ponovno učitavanje) i
  `PersistentLoadStrategyTest` (`storage/persist`).

## Demo

[demo/run_demo.sh](demo/run_demo.sh) pokreće sve razine redom: prvo `./gradlew -q installDist`, zatim Pass, 3, 4 i 5.
Za razinu 5 sam skript koristi privremeni direktorij iz `mktemp -d`. Pokreće se iz mape `engine/`:

```
bash demo/run_demo.sh
```

## Izbor jezika

Engine je u Javi 21, kao što je odlučeno u [odluci 001](../docs/odluke/001-arhitektura-harnessa.md)
(odjeljak 1, "Engine u Javi 21"). Razlozi:

- **Statički tipovi** hvataju greške sheme i tipova pri kompajliranju. Vrijednosti u engineu nose tipove
  `Long`, `String` i `Boolean`, a provjere tipova radi analyzer.
- **Standardna biblioteka bez vanjskih ovisnosti.** Kolekcije i `java.nio` pokrivaju sve, uključujući
  datoteke za perzistenciju. Jedina ovisnost je JUnit 5 u testovima.
- **`sealed`, `record` i pattern `switch` za AST.** Hijerarhije naredbi i izraza (`Statement`, `Expr`,
  `BoundStatement`, `BoundExpr`) su `sealed` sučelja, a čvorovi su `record`-i. Obrada ide `switch`-em s
  uzorcima, pa kompajler provjerava da su svi slučajevi pokriveni.
- **Gradle i JUnit 5 kao green gate.** Korak je zelen kad `./gradlew test` prolazi.

## Dokumentacija

- [docs/GRAMMAR.md](docs/GRAMMAR.md): leksička pravila, naredbe, izrazi i precedencija, tipovi, greške,
  meta-naredbe i ograničenje dubine izraza.
- [docs/INDEXES.md](docs/INDEXES.md): strukture indeksa (`HASH`, `BTREE`), sintaksa, NULL, sinkronizacija,
  odabir indeksa, plan i benchmark.
- [docs/PERSISTENCE.md](docs/PERSISTENCE.md): raspored na disku, catalog, stranice i RID-ovi, buffer pool,
  redoslijed pokretanja i trajnost pri prekidu procesa.
- [docs/ERRORS.md](docs/ERRORS.md): poruke grešaka po fazama (parser, analiza, izvršavanje, CLI i meta-naredbe)
  i pozicije u porukama.

## Ograničenja

- Redoslijed redova bez `ORDER BY` nije definiran. Engine ne jamči nikakav redoslijed rezultata.
- Nema `ORDER BY`, agregata (`COUNT`, `SUM`, ...), `GROUP BY` i transakcija (`BEGIN`, `COMMIT`, `ROLLBACK`).
- `INTEGER` nosi cijeli `long` raspon, od -9223372036854775808 do 9223372036854775807.
- Zaštita od preduboke rekurzije ne pokriva svaki slučaj. Izraz s previše zagrada ili `NOT` odbija se
  parserom s greškom `expression nested too deeply (max 200)`. Ako se stog ipak prepuni, engine ispisuje
  `statement too complex`. To ne vrijedi kad StackOverflowError padne tijekom statičke inicijalizacije klase
  na vrlo malom stogu (svježi JVM), jer tada zaštitna mreža nije aktivna.
