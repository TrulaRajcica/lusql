# Perzistencija lusql enginea

Ovaj dokument opisuje trajnu pohranu (staza A, faza 7) onako kako je kod stvarno radi. Test
`PersistenceDocTest` provjerava da su naslovi, ključne riječi i primjer u nastavku usklađeni s kodom.

## Raspored na disku

Baza je jedan direktorij. Otvara se s `Engine.open(dir, poolPages)`, a CLI ga prima kao `--data <dir>`.
U direktoriju su:

- `catalog` je binarna datoteka sheme svih tablica i indeksa (vidi odjeljak "Catalog prvi").
- Svaka tablica ima dvije datoteke: `<stem>.dir` i `<stem>.heap`. Stem je `t_` i hex kodiranje UTF-8
  bajtova imena tablice, pa tablica `users` ima `t_7573657273.dir` i `t_7573657273.heap`. Hex kodiranje
  znači da se imena koja se razlikuju samo velikim i malim slovima ne sudaraju ni na datotečnom sustavu
  koji ne razlikuje velika i mala slova.
- `catalog.tmp` postoji samo dok traje zapis cataloga. Pri otvaranju se briše.
- Sve datoteke tablica su podijeljene na stranice od 4096 B.
- `.dir`: stranica 0 je zaglavlje (magic, verzija i `slotCount`). Ostale stranice sadrže unose slotova,
  po 8 B po slotu, pa je 512 unosa po stranici.
- `.heap`: zapisi redova. Svaka stranica počinje s `freeOffset` (int na offsetu 0).

## Catalog prvi

Catalog se sprema prije svake promjene pohrane redova. Format je big-endian: `MAGIC` (0x4C534354),
`VERSION` (1), tablice (ime, stupci s imenom, tipom i oznakom nullable), zatim indeksi svake tablice
(ime, stupac, vrsta). Na kraju je CRC32 svih prethodnih bajtova kao long.

- Zapis je atomaran. Bajtovi idu u `catalog.tmp`, zatim `force(true)`, zatim `Files.move` s
  `ATOMIC_MOVE` preko `catalog`. Prekid prije move-a ostavlja stari catalog netaknut.
- Catalog se zapisuje nakon svake uspješne promjene u DDL-u (CREATE TABLE, DROP TABLE, ALTER TABLE ADD
  COLUMN, CREATE INDEX), a prije promjene pohrane redova. Executor prvo zove `catalog.create` i
  `sink.save`, pa tek onda `storage.createTable`.
- DROP TABLE prvo briše tablicu iz cataloga i sprema ga, a tek onda briše datoteke. Ako prekid nastupi
  između, datoteke ostaju siročad. Pri sljedećem otvaranju `PersistentStorage` briše sve `.dir` i
  `.heap` datoteke čiji stem ne pripada nijednoj tablici iz cataloga.
- Oštećen catalog (CRC, MAGIC, VERSION ili neispravna struktura) je glasna greška. Baca se
  `IllegalStateException` s porukom `corrupt catalog file: <putanja>: <razlog>`, a CLI je ispisuje kao
  `error: cannot open database: ...`. Djelomičan catalog se nikad ne učitava. Nepostojeći catalog znači
  praznu bazu.

## Stranice i RID-ovi

RID je broj slota u tablici. Slotovi idu uzastopno od 0 i nikad se ne ponovno koriste.

- Unos u direktoriju za slot je adresa zapisa u heapu, `(pageId << 32) | offset`, ili `TOMBSTONE`
  (-1) za obrisan red. DELETE upisuje TOMBSTONE u unos. Heap se pri tome ne dira, a slot ostaje.
- Zapis u heapu je int duljina i bajtovi koje vraća `RowCodec.encode`. Red mora stati u jednu stranicu,
  tj. `4 + duljina <= 4092`. Veći red se odbija s porukom `row too large: <tablica> needs <n> bytes,
  page holds 4092` prije ikakvog zapisa. Overflow stranice nisu podržane.
- UPDATE dodaje novi zapis na rep heapa, zatim preusmjerava unos slota na novu adresu. RID ostaje isti.
  Stara verzija ostaje u heapu kao smeće.
- Točka potvrde inserta je zapis novog `slotCount` u zaglavlje `.dir`. Insert radi tri koraka: zapis
  na rep heapa, unos u direktoriju, pa `slotCount`. Prekid prije trećeg koraka ostavlja red nevidljivim,
  a sljedeći insert koristi isti slot i prepisuje unos. Ne pojavljuje se napola vidljiv red.
- Nema kompakcije. Obrisani redovi i stare verzije ažuriranih redova ostaju u heapu.
- Dekodiranje ide isključivo kroz shemu iz cataloga. Zapis s više vrijednosti nego što shema ima daje
  `stored row longer than schema: <tablica>#<slot>`. Vrijednost koja ne odgovara tipu stupca daje
  `row does not match schema: <tablica>#<slot> column <stupac>`. Neispravan zapis daje
  `corrupt row: <tablica>#<slot>`. Stariji redovi kraći od sheme nakon ALTER TABLE ADD COLUMN dobivaju
  NULL na kraju.

## Buffer pool

- Kapacitet je ograničen. `Engine.open(dir, poolPages)` zadaje ga, a CLI koristi
  `DEFAULT_POOL_PAGES = 64`. Broj rezidentnih stranica nikad ne prelazi kapacitet, ni prolazno. Žrtva se
  izbacuje prije umetanja nove stranice.
- LRU: okviri su u access-orderu. Pogodak pomiče okvir na najsvježiji kraj. Pri promašaju u punom poolu
  izbacuje se najstariji NEPRIKVAČENI okvir. Prikvačena stranica se nikad ne izbacuje. Ako su sve
  prikvačene, promašaj baca `IllegalStateException` (`buffer pool exhausted`).
- Pin: `fetch` i `allocate` prikvače stranicu, `unpin` je otkvači. Nijedan pin ne traje preko granice
  poziva storagea.
- Politika je write-through: `unpin(page, true)` odmah zapisuje stranicu u datoteku. Nijedna stranica u poolu nije
  prljava, pa izbacivanje nikad ništa ne piše.
- Statistike su hits, misses, evictions i max_resident. Naredba `.stats` (samo u REPL-u, ne u skripti)
  ispisuje `buffer pool: capacity=... resident=... max_resident=... hits=... misses=... evictions=...`.
  U in-memory načinu rada ispisuje se `buffer pool: none (in-memory storage)`.

## Redoslijed pokretanja

`Engine.open` radi uvijek ovim redom:

1. `CatalogFile.load(dir)` briše `catalog.tmp`, zatim čita i provjerava catalog (ili vraća praznu bazu).
2. `PersistentStorage` briše siročad, pa za svaku tablicu otvara `.dir` i `.heap` i čita SAMO zaglavlje
   `.dir` kroz pool. Redovi se ne učitavaju.
3. Indeksi se grade ponovno iz definicija u katalogu. Za svaki indeks `IndexedStorage.createIndex(def)`
   prolazi po živim redovima i puni indeks.

Sadržaj indeksa se nikad ne serijalizira. Indeks je izveden iz redova. Da se sprema na disk, postojala
bi dva izvora istine koja se mogu razići. Nakon prekinute naredbe indeks bi mogao pokazivati na
nepotvrđene redove ili propuštati potvrđene. Gradnja iz redova jamči da indeks odgovara podacima.
Cijena je vrijeme otvaranja, koje raste s brojem redova.

## Trajnost i kill

- Zbog write-through politike, promjena stranice u datoteci (u OS-u) prije povratka iz naredbe. Potvrđena
  naredba zato preživljava SIGKILL procesa.
- fsync se radi samo u `PersistentStorage.close()`, koji force-a svaku datoteku tablice, i pri zapisu
  cataloga (force prije move-a). Nema fsync-a po naredbi.
- Potvrđena naredba se ne gubi. Naredba u letu može ostati djelomično primijenjena. Preživi prefiks
  redova koje je već zapisala, ništa više. Gubitak napajanja nije pokriven, jer nema fsync-a po naredbi.
- `KillAndReloadTest` dokazuje to na tri načina:
  - pravi CLI (`com.algebra.lusql.cli.Main --data <dir>`) se ubija SIGKILL-om (`destroyForcibly`) nakon
    ispisa `2 rows inserted`;
  - SIGKILL se šalje usred niza od 50 INSERT naredbi, a potvrđene naredbe moraju ostati u bazi;
  - `CrashDriver` umire s `halt(77)` u točki oko zapisa cataloga (prije ili poslije `sink.save`), za
    scenarije `alter-before-save`, `alter-after-save`, `rows-after-alter`, `drop-after-save`,
    `create-after-save` i `index-after-save`. Nakon toga se baza otvara i uspoređuje s in-memory Engineom
    nad istim naredbama.

## Testovi i upotreba

Iz direktorija `engine/`:

- `lusql --data <dir> [script.sql]` otvara bazu u `<dir>`. Bez skripte ulazi REPL, a sa skriptom izvršava
  skriptu.
- `./gradlew run --args="--data <dir>"` pokreće isti CLI kroz Gradle.
- `PersistentLoadStrategyTest` radi s poolom od 16 stranica i 20000 redova. Radni skup je najmanje 10x
  veći od poola (najmanje 160 stranica). Test provjerava da rezidentnih stranica nikad nema više od 16 i
  da su rezultati jednaki `InMemoryStorage`-u.
- `PersistentEngineTest` provjerava restart (podaci, shema i indeksi), siročad nakon DROP-a, oštećen
  catalog i golden skripte nad diskom (pass, join i index tier).
- `KillAndReloadTest` provjerava SIGKILL pravog CLI-ja i `CrashDriver` scenarije.

## Izvan opsega

- WAL i transakcije. Nema dnevnika, nema COMMIT ni ROLLBACK. Svaka naredba je zasebna.
- Gubitak napajanja. Nema fsync-a po naredbi.
- Kompakcija. Heap i direktorij samo rastu.
- Overflow stranice. Red mora stati u jednu stranicu.
- Višeprocesni pristup i zaključavanje. Baza se koristi iz jednog procesa, a `PersistentStorage` i
  `BufferPool` nisu sigurni za višenitni rad.
- Serijalizacija indeksa. Indeksi se grade iz redova pri otvaranju.
- Test s 1-2 GB podataka i `-Xmx256m` je ručni demo izvan CI-ja. Nije dio testnog skupa.

Primjer koji `PersistenceDocTest` izvršava nad persistentnim engineom. Nakon zatvaranja i ponovnog
otvaranja iste baze, SELECT iz primjera vraća isti rezultat:

```sql
CREATE TABLE kupci (id INTEGER, ime TEXT, grad TEXT);
INSERT INTO kupci VALUES (1, 'Ada', 'Zagreb'), (2, 'Ben', 'Split'), (3, 'Cy', 'Zagreb');
CREATE INDEX idx_kupci_id ON kupci(id) USING HASH;
SELECT id, ime, grad FROM kupci WHERE grad = 'Zagreb';
.plan SELECT * FROM kupci WHERE id = 2;
```
