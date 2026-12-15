# Indeksi lusql enginea

Ovaj dokument opisuje indekse iz faze 6 onako kako ih kod stvarno radi. Test `IndexDocTest`
provjerava da su naslovi, ključne riječi i primjer u nastavku usklađeni s kodom.

## Strukture

Postoje dvije vrste indeksa, obje iza sučelja `Index`:

- **HASH** je `HashIndex` nad `HashMap`-om. Jednakost (`=`) radi u O(1) u prosjeku. Raspon nije
  podržan.
- **BTREE** je `SortedIndex` nad `TreeMap`-om uređenim po `Values::compare`. Podržava jednakost i
  raspone, a pronalazak ključa je O(log n).

I jedna i druga struktura čuva ključ, a uz njega popis RID-ova sortiran po slotu. Duplikati ključa
su normalni. HASH prihvaća ključeve tipa `Long`, `String` i `Boolean`; za druge vrijednosti baca
`IllegalArgumentException`. NULL se u indeks ne sprema (vidi odjeljak NULL).

## Sintaksa

Oblik naredbe je `CREATE INDEX <ime> ON <tablica>(<stupac>) USING HASH|BTREE`.

- `USING` je obavezan. `CREATE INDEX i ON t(c);` bez `USING` je greška parsiranja.
- Indeks se gradi nad jednim stupcem. Ime indeksa je globalno jedinstveno; ponovljeno ime daje
  grešku `index already exists: <ime>`.
- Nepostojeća tablica ili stupac daje grešku analize (`no such table: ...`, `no such column: ...`).
- `INDEX`, `USING`, `HASH`, `BTREE` i `BETWEEN` su kontekstne riječi, a ne rezervirane. Lekser ih
  ne vraća kao ključne riječi, pa su na drugim mjestima obična imena. Primjer je
  `CREATE TABLE index (between INTEGER)` iz `GRAMMAR.md`.
- `x BETWEEN a AND b` parser odmah prevodi u `(x >= a) AND (x <= b)`. Planer zato ne razlikuje
  `BETWEEN` od ručno napisanih uvjeta.

## NULL

Odluka: NULL ključevi se ne indeksiraju. Backfill pri `CREATE INDEX` i održavanje pri
`INSERT`/`UPDATE`/`DELETE` preskaču NULL vrijednosti.

- `x = NULL` i `x IS [NOT] NULL` nikad ne idu kroz indeks. Planer ne uzima NULL literal kao
  prikladan uvjet, a `IS [NOT] NULL` nije uvjet za indeks. Oba se izvršavaju kao `SeqScan` + `Filter`.
- `x = NULL` po trovrijednosnoj logici daje UNKNOWN, a WHERE propušta samo TRUE. Zato `x = NULL`
  uvijek vraća 0 redova, s indeksom ili bez njega.

## Sinkronizacija

- `IndexedStorage` je jedini put pisanja redova za slojeve iznad storagea. Svaki `INSERT`,
  `UPDATE` i `DELETE` prolazi kroz njega i ažurira sve indekse tablice.
- Mutacije su validate-then-apply: prvo storage provjeri naredbu i baci grešku prije ikakve
  promjene, tek onda se mijenjaju indeksi. Neuspjela naredba ne ostavlja indeks nesinkroniziran.
- `CREATE INDEX` puni indeks (backfill) prolazom po živim redovima. Indeks se registrira tek nakon
  uspješne izgradnje.
- `DROP TABLE` briše indekse tablice i iz kataloga i iz storagea. Razlog: nakon `DROP` pa
  `CREATE TABLE` slotovi kreću od 0, pa bi zaostali indeks tiho pokazivao na nove redove.
  `CREATE TABLE` također uklanja indekse tablice.
- `ALTER TABLE ... ADD COLUMN` ne kvari indekse, jer se pozicija stupca računa pri svakoj upotrebi
  po imenu iz kataloga, a ne čuva kao broj.
- Zastarjeli unos je glasna greška. Ako `IndexScan` naiđe na RID kojeg nema ili na red čija
  vrijednost ne zadovoljava uvjet, baca `IllegalStateException` s porukom
  `stale index entry: <indeks> -> <tablica>#<slot>`. U REPL-u i skripti to se ispisuje kao
  `error: internal error: ...`. Krivi red se nikad ne vraća. Kroz SQL naredbe ovakvo stanje ne bi
  smjelo nastati.

## Odabir indeksa

Indeks se bira samo za `SELECT` nad jednom tablicom s `WHERE` klauzulom. Pravila se primjenjuju
redom (`Planner.planIndexed`):

1. Prikladan je konjunkt oblika `stupac op literal`, gdje je op `=`, `<`, `<=`, `>` ili `>=`. Ako je
   literal lijevo, operator se zrcali. NULL literal nije prikladan.
2. Prvi `=` uvjet na stupcu s HASH indeksom.
3. Inače, prvi `=` uvjet na stupcu s BTREE indeksom.
4. Inače, prvi raspon nad BTREE indeksom. Donja granica je prvi `>` ili `>=` na tom stupcu, a gornja
   prvi `<` ili `<=`.
5. Inače, `SeqScan` + `Filter`.

Dodatna pravila:

- HASH nikad ne služi za raspon. `hcol BETWEEN 1 AND 3` nad HASH indeksom pada na `SeqScan` +
  `Filter`. To je dokumentirani kompromis: HASH nema uređenje, pa planer za raspon ne koristi HASH
  indeks. Za raspon treba BTREE.
- OR, NOT, `<>`, `IS [NOT] NULL`, usporedba dvaju stupaca (`a = b`) i NULL literal ne koriste
  indeks.
- Konjunkti koje indeks nije iskoristio ostaju u `Filter`-u iznad `IndexScan`-a (rezidualni
  filter).
- Rezultat je isti skup redova kao kod `SeqScan`-a. Redoslijed redova se može razlikovati.
- Za joinove indeks se koristi samo na unutarnjoj strani. Ako `ON` sadrži konjunkt `k.col = p.col`,
  gdje je `p` već postavljen izvor, a `k` ima HASH ili BTREE indeks na `col`, planer koristi
  `IndexNestedLoopJoin` s `IndexLookup`-om na unutarnjoj strani. Prvi takav konjunkt određuje
  stupac. Inače se koristi `NestedLoopJoin` + `SeqScan`. Literal, OR i `<>` nikad ne pokreću
  lookup.
- WHERE se ne premješta u joinove. Primjenjuje se kao `Filter` iznad joina, a za odabir indeksa u
  joinu se ne koristi. Redoslijed joinova određuje postojeća heuristika `joinOrder` (veća tablica
  vani, manja unutra), koja se indeksima ne mijenja.

## Plan

`.plan <select>` ispisuje stablo plana bez izvršavanja upita. Radi u dva oblika:

- u REPL-u, kao jedan redak: `.plan SELECT * FROM ljudi WHERE id = 3;` (završni `;` je dopušten)
- u skripti, kao naredba koja završava s `;`

Za naredbe koje nisu `SELECT` ispisuje se `error: plan is only available for SELECT`. Plan ne mijenja
podatke ni katalog.

Format: prvi redak je korijen stabla, a djeca slijede s granama `├─` i `└─`. Potomci zadnjeg djeteta
uvučeni su razmacima umjesto vertikalne linije. Primjer s indeksom na jednakost:

```text
Project
└─ IndexScan(ljudi, idx_ljudi_id, id = 3)
```

Primjer s rasponom preko BTREE indeksa:

```text
Project
└─ IndexScan(ljudi, idx_ljudi_godine, godine >= 25 AND godine <= 35)
```

Primjer s rezidualnim filtrom iznad indeksa (`SELECT * FROM ljudi WHERE id = 3 AND grad = 'Split'`):

```text
Project
└─ Filter
   └─ IndexScan(ljudi, idx_ljudi_id, id = 3)
```

Primjer s `SeqScan`-om, jer je raspon nad HASH stupcem (`SELECT * FROM ljudi WHERE id BETWEEN 1 AND 3`):

```text
Project
└─ Filter
   └─ SeqScan(ljudi)
```

Sljedeći blok je skripta koju `IndexDocTest` izvršava na novom `Engine`-u. Sadrži tablicu s redovima,
indekse oba tipa, jedan SELECT i tri `.plan` retka (jednakost preko HASH-a, raspon preko BTREE-a,
raspon nad HASH stupcem):

```sql
CREATE TABLE ljudi (id INTEGER, grad TEXT, godine INTEGER);
INSERT INTO ljudi VALUES (1, 'Zagreb', 30), (2, 'Split', NULL), (3, 'Rijeka', 40), (4, 'Zagreb', 25);
CREATE INDEX idx_ljudi_id ON ljudi(id) USING HASH;
CREATE INDEX idx_ljudi_godine ON ljudi(godine) USING BTREE;
SELECT id, grad FROM ljudi WHERE godine >= 30;
.plan SELECT * FROM ljudi WHERE id = 3;
.plan SELECT * FROM ljudi WHERE godine BETWEEN 25 AND 35;
.plan SELECT * FROM ljudi WHERE id BETWEEN 1 AND 3;
```

## Benchmark

Benchmark je test `IndexBenchmarkTest` u paketu `bench`. Pokreće se iz `engine/` naredbom:

```
./gradlew test --tests *IndexBenchmarkTest
```

Što mjeri:

- tablica `bench(id INTEGER, grp INTEGER, name TEXT)` s 20000 redova, HASH indeks na `id` i BTREE
  indeks na `grp`
- 200 upita jednakosti (`id = k`) i 200 upita raspona (`grp BETWEEN g AND g + 2`), uz fiksni seed 42
- prije mjerenja, provjera da indeksni i `SeqScan` plan vraćaju isti skup redova
- 3 runde zagrijavanja, pa 5 mjernih rundi; za svaku vrstu upita uzima se medijan

Pragovi: ubrzanje jednakosti mora biti najmanje 5x, a ubrzanje raspona najmanje 3x. Ispod toga test
pada. Rezultat ovisi o stroju na kojem se pokreće.

Izvještaj se piše u `build/reports/index-benchmark.txt` (relativno na `engine/`), u obliku
`index benchmark: rows=20000 queries=200 | eq: seq=..., hash=..., speedup=...x | range: seq=...,
btree=..., speedup=...x`.

## Izvan opsega

- `DROP INDEX`. Indeks nestaje samo zajedno s tablicom (`DROP TABLE`).
- Višestupčani indeksi. Indeks se gradi samo nad jednim stupcem.
- `UNIQUE` indeksi. Duplikati ključa su dozvoljeni.
- Indeksi za `UPDATE` i `DELETE`. Te naredbe i dalje skeniraju tablicu preko `storage.scan`, a
  indeksi se samo održavaju.
- Cost model. Odabir indeksa je fiksno pravilo, a ne procjena troška.
- Perzistencija sadržaja indeksa. Indeksi žive u memoriji, a faza 7 ih gradi iz redova.
