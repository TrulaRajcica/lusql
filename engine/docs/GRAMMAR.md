# Gramatika SQL podskupa (lusql)

Ovaj dokument opisuje zamrznuti SQL podskup koji lexer i parser (`com.algebra.lusql.lexer`, `com.algebra.lusql.parser`)
stvarno prihvaćaju. Ako se dokument i kod raziđu, `GrammarDocTest` to prijavljuje. Sve što nije opisano ovdje
je izvan podskupa i parser to odbija greškom `ParseException`.

## Leksička pravila

- **Razmaci.** Razmak, tab, `\r` i `\n` su separatori i preskaču se.
- **Komentari.** `--` počinje komentar koji traje do kraja retka. Komentar se preskače.
- **Identifikatori.** Oblik je `[A-Za-z_][A-Za-z0-9_]*`, samo ASCII. Prefiks ključne riječi se ne odvaja, pa je
  `selector` jedan identifikator. Identifikatori čuvaju veličinu slova i uspoređuju se case-sensitive:
  `Name` i `name` su dva različita imena.
- **Ključne riječi.** Ključne riječi su case-insensitive: `select`, `Select` i `SELECT` su isti token.
  Točan popis rezerviranih riječi (`Lexer.KEYWORDS`, uz literale TRUE i FALSE):
  SELECT, FROM, WHERE, INSERT, INTO, VALUES, UPDATE, SET, DELETE, CREATE, TABLE, DROP, ALTER, ADD, COLUMN,
  IF, EXISTS, AND, OR, NOT, IS, NULL, JOIN, ON, INNER, LEFT, RIGHT, FULL, OUTER, CROSS, TRUE, FALSE.
  LEFT, RIGHT, FULL, OUTER i CROSS su rezervirani samo da ne bi tiho postali alias tablice; parser ih nigdje
  ne prihvaća.
- **Nerezervirane riječi.** Imena tipova INTEGER, BIGINT, TEXT, VARCHAR i BOOLEAN nisu rezervirana, kao ni
  riječi ORDER i COUNT. Mogu biti imena tablica i stupaca. Tip se u parseru prepoznaje po tekstu identifikatora
  na mjestu tipa.
- **Logički literali.** TRUE i FALSE (bez obzira na veličinu slova) su BOOLEAN literali.
- **Cijeli brojevi.** Oblik je `[0-9]+`, ili `-` odmah iza kojeg slijedi znamenka. Predznak je dio literala, jer
  podskup nema aritmetiku. Vrijednost mora biti u rasponu `long`, od -9223372036854775808 do 9223372036854775807.
  Broj odmah iza kojeg slijedi slovo ili `_` (npr. `12abc`) je greška `invalid number`.
- **Stringovi.** Oblik je `'...'`. Dva uzastopna apostrofa `''` unutar stringa znače jedan apostrof, pa je
  `'it''s'` tekst `it's`. String smije sadržavati i novi redak. Nezatvoren string je greška na poziciji
  početnog apostrofa.
- **Operatori i interpunkcija.** `=`, `<>`, `<`, `<=`, `>`, `>=`, `(`, `)`, `,`, `;`, `*`, `.`. Operatori se
  prepoznaju po najdužem podudaranju: `<=`, `<>` i `>=` imaju prednost pred `<` i `>`. Zapis `< >` s razmakom
  su dva tokena.
- **Pozicije.** Redak i stupac počinju od 1. Stupac se povećava za jedan za svaki znak, uključujući `\r` i tab.
  Novi redak povećava redak i postavlja stupac na 1. Pozicija greške je prvi znak tokena.
- **Leksičke greške.** Svaki znak koji nije dio gore navedenog daje grešku `unexpected character: 'X'`. To
  uključuje `@`, `!` (sam, bez `=`), `+`, `"` i `-` koji nije odmah ispred znamenke. Ostale leksičke
  greške su `unterminated string literal`, `invalid number: <tekst>` i `integer literal out of range: <tekst>`.

## Naredbe

Podržano je sedam naredbi. Gramatika je zapisana u EBNF notaciji: `[ ... ]` je opcionalno, `{ ... }` ponavljanje
nula ili više puta, a `|` izbor. Velika slova su ključne riječi, a `IDENTIFIER`, `INTEGER_LITERAL`,
`STRING_LITERAL` i `BOOLEAN_LITERAL` su tokeni iz lexera.

```ebnf
naredba      := createTable | dropTable | alterTable | select | insert | update | delete

createTable  := CREATE TABLE ident '(' columnDef { ',' columnDef } ')'
columnDef    := ident typeName [ NOT NULL ]
dropTable    := DROP TABLE [ IF EXISTS ] ident
alterTable   := ALTER TABLE ident ADD COLUMN columnDef

select       := SELECT ( '*' | colRef { ',' colRef } ) FROM tableRef { join } [ WHERE expr ]
colRef       := ident [ '.' ident ]
tableRef     := ident [ ident ]
join         := [ INNER ] JOIN tableRef ON expr
insert       := INSERT INTO ident [ '(' ident { ',' ident } ')' ]
                VALUES valueRow { ',' valueRow }
valueRow     := '(' literal { ',' literal } ')'
update       := UPDATE ident SET assignment { ',' assignment } [ WHERE expr ]
assignment   := ident '=' literal
delete       := DELETE FROM ident [ WHERE expr ]

literal      := INTEGER_LITERAL | STRING_LITERAL | BOOLEAN_LITERAL | NULL
ident        := IDENTIFIER
typeName     := IDENTIFIER          (vidi odjeljak Tipovi)
```

- **Terminator.** Naredba se završava s `;`. Pojedinačna naredba (`Parser.parse`) smije, ali ne mora imati `;`
  na kraju, a poslije nje mora slijediti kraj ulaza. Niz naredbi (`Parser.parseAll`) razdvaja se s `;`. Zadnja
  naredba smije biti bez `;`. Prazne naredbe (`;;`, samo komentari) se preskaču. Separator unutar stringa
  (`'a;b'`) ne razdvaja naredbe, jer se niz dijeli nad tokenima, a ne nad tekstom.
- **Dispatch.** Naredba počinje ključnom riječi CREATE, DROP, ALTER, SELECT, INSERT, UPDATE ili DELETE. Bilo
  što drugo je greška `expected statement but found <x>`.
- **SELECT** čita glavnu tablicu i niz `[INNER] JOIN ... ON` klauzula. Alias tablice piše se bez `AS`, a samo
  token IDENTIFIER može biti alias (ključne riječi nikad). Stupci se mogu kvalificirati s `t.c`, u projekciji
  i u izrazima (`WHERE` i `ON`). Što je dopušteno i je li ime dvosmisleno odlučuje analyzer.
- **Parser ne provjerava** postojanje tablica i stupaca, broj vrijednosti u `VALUES`, tipove vrijednosti ni
  duplikate stupaca. To radi analyzer (faza 4).

## Izrazi i precedencija

Izrazi se pojavljuju u `WHERE` klauzuli. Gramatika (od najslabijeg vezanja prema najjačem):

```ebnf
expr      := orExpr
orExpr    := andExpr { OR andExpr }
andExpr   := notExpr { AND notExpr }
notExpr   := NOT notExpr | isExpr
isExpr    := cmpExpr [ IS [ NOT ] NULL ]
cmpExpr   := primary [ cmpOp primary ]
cmpOp     := '=' | '<>' | '<' | '<=' | '>' | '>='
primary   := INTEGER_LITERAL | STRING_LITERAL | BOOLEAN_LITERAL | NULL
           | IDENTIFIER [ '.' IDENTIFIER ] | '(' expr ')'
```

Tablica precedencije, od najslabijeg prema najjačem vezanju:

| Razina | Operator | Oblik | Asocijativnost |
|---|---|---|---|
| 1 (najslabije) | `OR` | binarni | lijevo |
| 2 | `AND` | binarni | lijevo |
| 3 | `NOT` | prefiksni | - |
| 4 | `IS [NOT] NULL` | postfiksni, najviše jednom | - |
| 5 | `=`, `<>`, `<`, `<=`, `>`, `>=` | binarni | neasocijativno |
| 6 (najjače) | literal, identifikator, zagrade | - | - |

Posljedice:

- `a OR b AND c` je `a OR (b AND c)`, jer je `AND` jače od `OR`.
- `a AND b OR c` je `(a AND b) OR c`. `AND` i `OR` su lijevo asocijativni.
- `NOT a = 1` je `NOT (a = 1)`, jer je usporedba jača od `NOT`.
- `a IS NULL` i `a IS NOT NULL` su postfiksni oblici. `a = b IS NULL` je `(a = b) IS NULL`.
- Usporedbe su neasocijativne: `a = b = c` je greška `expected end of input but found =`.
- Usporedba ne smije slijediti `IS [NOT] NULL`, a `IS` se ne smije ponoviti: `a IS NULL IS NULL` je greška.
- Literal `NULL` je dopušten na mjestu primarnog izraza, pa `a = NULL` parsira. Značenje NULL-a
  (trovrijednosna logika) se računa u fazi 4, a parser ga ne mijenja.

Dubina ugniježđenja izraza (zagrade i `NOT`) ograničena je na `Parser.MAX_EXPRESSION_DEPTH = 200`.

## Tipovi

| Ime u SQL-u | Tip u katalogu | Java nositelj | Napomena |
|---|---|---|---|
| `INTEGER` | `INTEGER` | `Long` | |
| `BIGINT` | `BIGINT` | `Long` | |
| `TEXT` | `TEXT` | `String` | |
| `VARCHAR` | `TEXT` | `String` | alias za `TEXT`; duljina se ne prihvaća, pa je `VARCHAR(10)` greška |
| `BOOLEAN` | `BOOLEAN` | `Boolean` | |

- Ime tipa se uspoređuje bez obzira na veličinu slova. Svako drugo ime na mjestu tipa daje grešku
  `unknown type: <ime>` (npr. `DOUBLE`).
- Cjelobrojni literal se u AST-u uvijek sprema kao `Long` s tipom `INTEGER`, bez obzira na to koji je tip
  stupca. Provjeru tipa radi analyzer (faza 4).
- Literal `NULL` nema tip. Smije se pojaviti na mjestu literala, a dopuštenost za stupac (`NOT NULL`) provjerava
  katalog i analyzer.
- Opcija `NOT NULL` u definiciji stupca se bilježi kao `nullable = false`. Parser ne provjerava njezinu
  kombinaciju s `ALTER TABLE`.

## Greške

Svaka greška leksera ili parsera izlazi kao `ParseException` (lexer `LexException` se pretvara u nju) i ima
poruku u obliku:

```
parse error at line L, column C: <razlog>
```

`L` i `C` su 1-bazirani redak i stupac prvog znaka tokena na kojem je parsiranje stalo. Na kraju ulaza
pozicija je iza zadnjeg znaka. `<razlog>` je jedan od sljedećih:

Leksičke greške:

- `unexpected character: 'X'`
- `unterminated string literal`
- `invalid number: <tekst>`
- `integer literal out of range: <tekst>`

Parserske greške (`<x>` je `end of input` na kraju ulaza, `'tekst'` za string, inače tekst tokena):

- `expected statement but found <x>`
- `expected end of input but found <x>`
- `expected ; but found <x>`
- `expected <KEYWORD> but found <x>` (npr. `expected TABLE but found t`, `expected ON but found <x>`,
  `expected JOIN but found <x>`)
- `expected identifier but found <x>`
- `expected type name but found <x>`
- `unknown type: <ime>`
- `expected literal but found <x>`
- `expected column name or * but found <x>`
- `expected , or ) but found <x>`
- `expected ) but found <x>`
- `expected = but found <x>`
- `expected expression but found <x>`
- `expected NULL but found <x>`
- `expression nested too deeply (max 200)`

## Primjeri

Svaka naredba u primjeru završava s `;`. Blok je koristan za `Parser.parseAll`.

```sql
-- Sve sedam naredbi podskupa, redom DDL pa DML
CREATE TABLE users (id INTEGER NOT NULL, name VARCHAR, age BIGINT, active BOOLEAN);
DROP TABLE IF EXISTS staro;
ALTER TABLE users ADD COLUMN city_id INTEGER;
INSERT INTO users (id, name) VALUES (1, 'Ada'), (2, 'O''Brien');
INSERT INTO users VALUES (3, 'Cy', 40, TRUE);
select * from users;
SELECT name, age FROM users WHERE age >= 30 AND NOT active IS NULL;
UPDATE users SET age = 31, active = FALSE WHERE id = 1 OR name = 'Ada';
DELETE FROM users WHERE age IS NOT NULL AND age < 18;
SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id INNER JOIN orders o ON o.user_id = u.id WHERE u.age > 20;
```

## Izvan opsega

Sljedeće nije u podskupu. Parser to odbija s greškom `ParseException`:

- `LEFT`/`RIGHT`/`FULL OUTER JOIN`, `CROSS JOIN`, `USING`, `AS` za alias, `t.*` i `FROM` lista sa zarezom.
- `CREATE INDEX` i naredba `.plan`: faza 6.
- `ORDER BY`, `GROUP BY`, agregati (`COUNT`, `SUM`, ...), `DISTINCT`, `LIMIT`, podupiti.
- Aritmetika (`+`, `-` između izraza, `*` kao množenje), `!=`, `BETWEEN`, `IN`, `LIKE`.
- Navodnički identifikatori (`"ime"`), decimalni brojevi i tip `DOUBLE`.
- `VARCHAR(n)`, `PRIMARY KEY`, `UNIQUE`, `DEFAULT`, `DROP COLUMN`, `RENAME COLUMN`.
- Izrazi (osim literala) u `VALUES` i `SET`, te `INSERT ... SELECT`.
- Transakcije (`BEGIN`, `COMMIT`, `ROLLBACK`).

Sljedeći primjeri su izvan podskupa. Svaki neprazni redak je jedna naredba koju parser mora odbiti:

```sql-invalid
SELECT * FROM a JOIN b;
SELECT * FROM users ORDER BY age;
SELECT a FROM t GROUP BY a;
SELECT COUNT(*) FROM t;
SELECT DISTINCT a FROM t;
SELECT a FROM t LIMIT 10;
SELECT a FROM t WHERE a != 1;
SELECT a FROM t WHERE a + 1 = 2;
SELECT a FROM t WHERE a BETWEEN 1 AND 2;
SELECT a FROM t WHERE a IN (1, 2);
SELECT a FROM t WHERE a LIKE 'x%';
SELECT * FROM (SELECT * FROM t);
SELECT * FROM a LEFT JOIN b ON a.x = b.y;
SELECT "name" FROM users;
SELECT * FROM t WHERE a = 1.5;
CREATE INDEX idx ON t (a);
CREATE TABLE t (a DOUBLE);
CREATE TABLE t (a VARCHAR(10));
CREATE TABLE t (a INTEGER PRIMARY KEY);
ALTER TABLE t DROP COLUMN a;
ALTER TABLE t RENAME COLUMN a TO b;
INSERT INTO t VALUES (1 + 1);
INSERT INTO t VALUES (a);
INSERT INTO t SELECT * FROM u;
UPDATE t SET a = b;
BEGIN;
COMMIT;
```
