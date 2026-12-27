# Poruke grešaka (lusql)

Ovaj dokument je popis svih poruka grešaka koje korisnik može vidjeti iz SQL-a, CLI-ja i meta-naredbi.
Svaka greška ima točno jednu poruku. Poruke su međusobno različite, ne sadrže imena Java klasa i ne sadrže
riječi `internal error`. `ErrorMessageAdversarialTest` provjerava da svaka poruka iz testa odgovara nekom
predlošku ispod. U predlošcima su `<x>`, `<ime>`, `<L>`, `<C>` i slično zamjenski znakovi (wildcard) za
konkretnu vrijednost.

## Format

Engine -> `SqlException.getMessage()`: poruka je običan tekst bez prefiksa. ScriptRunner i REPL ispisuju
`error: ` + poruka, a uspješan rezultat ispisuju bez prefiksa. Neuspjela naredba ne mijenja podatke ni catalog
(validate-then-apply): provjera cijele naredbe završava prije nego što executor dotakne ijedan red.

## Leksičke i parserske greške

Svaka poruka ima oblik `parse error at line <L>, column <C>: <razlog>` (vidi odjeljak Pozicije). Razlozi:

Leksičke greške:

- `parse error at line <L>, column <C>: unexpected character: '<X>'`
- `parse error at line <L>, column <C>: unterminated string literal`
- `parse error at line <L>, column <C>: invalid number: <tekst>`
- `parse error at line <L>, column <C>: integer literal out of range: <tekst>`

Parserske greške (`<x>` je `end of input` na kraju ulaza, `'tekst'` za string, inače tekst tokena):

- `parse error at line <L>, column <C>: expected statement but found <x>`
- `parse error at line <L>, column <C>: expected end of input but found <x>`
- `parse error at line <L>, column <C>: expected ; but found <x>` (samo kroz `Parser.parseAll`; `Engine.execute` prima jednu naredbu, pa se iz SQL-a ne dobiva)
- `parse error at line <L>, column <C>: expected TABLE but found <x>`
- `parse error at line <L>, column <C>: expected FROM but found <x>`
- `parse error at line <L>, column <C>: expected INTO but found <x>`
- `parse error at line <L>, column <C>: expected VALUES but found <x>`
- `parse error at line <L>, column <C>: expected SET but found <x>`
- `parse error at line <L>, column <C>: expected ON but found <x>`
- `parse error at line <L>, column <C>: expected JOIN but found <x>`
- `parse error at line <L>, column <C>: expected EXISTS but found <x>`
- `parse error at line <L>, column <C>: expected ADD but found <x>`
- `parse error at line <L>, column <C>: expected COLUMN but found <x>`
- `parse error at line <L>, column <C>: expected NULL but found <x>`
- `parse error at line <L>, column <C>: expected USING but found <x>`
- `parse error at line <L>, column <C>: expected HASH or BTREE but found <x>`
- `parse error at line <L>, column <C>: expected identifier but found <x>`
- `parse error at line <L>, column <C>: expected type name but found <x>`
- `parse error at line <L>, column <C>: unknown type: <ime>`
- `parse error at line <L>, column <C>: expected literal but found <x>`
- `parse error at line <L>, column <C>: expected column name or * but found <x>`
- `parse error at line <L>, column <C>: expected , or ) but found <x>`
- `parse error at line <L>, column <C>: expected ) but found <x>`
- `parse error at line <L>, column <C>: expected ( but found <x>`
- `parse error at line <L>, column <C>: expected = but found <x>`
- `parse error at line <L>, column <C>: expected expression but found <x>`
- `parse error at line <L>, column <C>: expression nested too deeply (max 200)`

## Greške analize

Analyzer greške nemaju poziciju, ali imenuju objekt (tablicu, stupac, tip, alias). Prva greška pobjeđuje.

- `no such table: <ime>`
- `no such column: <ime>`
- `no such column: <alias>.<ime>` (kvalificirano ime u SELECT-u s više izvora)
- `table already exists: <ime>`
- `duplicate column: <ime>`
- `ambiguous column: <ime>`
- `no such table or alias: <ime>`
- `duplicate table alias: <ime>`
- `type mismatch: column <ime> is <TIP> but value is <TIP>`
- `type mismatch: cannot compare <TIP> with <TIP>`
- `type mismatch: expected BOOLEAN but got <TIP>`
- `null value in non-nullable column: <ime>`
- `value count mismatch: expected <n> values, got <m>`
- `invalid schema: added column <ime> must be nullable`
- `index already exists: <ime>`
- `qualified column references are not supported: <ime>.<ime>` (u UPDATE i DELETE, gdje postoji samo jedna tablica)

## Greške izvršavanja i pohrane

- `plan is only available for SELECT` (`Engine.explain` i `.plan` za naredbu koja nije SELECT)
- `statement too complex` (zaštitna mreža za naredbu čija je obrada preduboka; parser ograničava dubinu izraza, pa se obično ne dobiva)
- `no such table: <ime>` (pohrana; analyzer to hvata ranije, pa se iz SQL-a ne dobiva)
- `table already exists: <ime>` (pohrana; analyzer to hvata ranije, pa se iz SQL-a ne dobiva)
- `row too large: <tablica> needs <n> bytes, page holds <max>` (samo uz `--data`; cijela INSERT/UPDATE naredba se odbija prije ikakvog zapisa)

## CLI i meta-naredbe

Sve poruke ispisuje CLI s prefiksom `error: ` (osim ispisa upotrebe). Meta-naredbe rade u REPL-u.

- `usage: lusql [--data <dir>] [script.sql]` (krivi broj argumenata, izlazni kod 2)
- `error: cannot read file: <path>` (skripta se ne može pročitati, izlazni kod 1)
- `error: cannot open database: not a directory: <path>` (`--data` pokazuje na postojeću datoteku koja nije direktorij, izlazni kod 1)
- `error: cannot open database: i/o error: <path>` (`--data` direktorij se ne može stvoriti ni pročitati, npr. roditelj je datoteka ili nema prava, izlazni kod 1)
- `error: cannot open database: <poruka>` (`--data` direktorij se ne može otvoriti zbog oštećenih datoteka, npr. `corrupt catalog file: ...`, izlazni kod 1)
- `error: usage: .schema <table>`
- `error: usage: .plan <select>`
- `error: unknown command: <cmd>`
- `usage: lusql [--data <dir>] --web [port]` (krivi broj argumenata uz `--web`, izlazni kod 2)
- `error: invalid port: <port>` (port nije broj u rasponu 0-65535, izlazni kod 2)
- `error: cannot start web console: <poruka>` (npr. port je zauzet, izlazni kod 1)
- `error: <poruka>` (poruka SQL greške iz odjeljaka iznad, npr. `error: no such table: <ime>` za `.schema`)

## Pozicije

Parserske i leksičke greške nose poziciju u obliku `parse error at line L, column C: <razlog>`. Redak i stupac
su 1-bazirani. Stupac se povećava za jedan za svaki znak, uključujući tab i `\r`; `\n` povećava redak i
postavlja stupac na 1. Pozicija je prvi znak tokena na kojem je parsiranje stalo, a za grešku na kraju ulaza
pozicija je iza zadnjeg znaka. Nezatvoren string javlja poziciju početnog apostrofa.

Pozicija je relativna na početak komada naredbe, uključujući komentare ispred naredbe u istom komadu (ugovor
iz S-409): skripta i REPL dijele ulaz na naredbe po `;`, a svaka naredba se parsira zasebno zajedno s
komentarima koji joj prethode. Zato ista neispravna naredba javlja isti stupac bez obzira na to koliko je
naredbi bilo prije nje, a redak se povećava za svaki redak komentara ispred nje. Apsolutne pozicije u
datoteci se ne javljaju.

Analyzer greške nemaju poziciju, ali imenuju objekt (tablicu, stupac, tip, alias).

## Web konzola (HTTP)

Web konzola (`--web`) vraća ove poruke u tijelu odgovora uz odgovarajući HTTP status. Poruka ide kao običan tekst
s retkom završetka.

- `error: not found` (404, nepoznata putanja)
- `error: method not allowed` (405, pogrešna metoda za putanju)
- `error: forbidden origin` (403, zaglavlje `Origin` nije 127.0.0.1 ili localhost)
- `error: request body too large (max 1048576 bytes)` (413)
- `error: request body is not valid UTF-8` (400)
- `error: internal error` (500)

SQL greške ne spadaju ovdje: vraćaju se sa statusom 200 kao redak `error: ...`, isto kao u script modeu.
