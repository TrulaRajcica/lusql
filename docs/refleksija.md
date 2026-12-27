# Refleksija: gradnja lusql-a kroz agent harness

> Stanje nakon faze 8, evala v2 i popravaka G1–G5 (gradnja `a83ab39`, harness `f88921d`). Dokazi za svaku
> tvrdnju su u [`dokazi.md`](dokazi.md).

## Ukratko

Engine je prošao svih 9 faza gradnje (0–8) i dvije faze održavanja: 68 koraka, 601 test, tri golden skripte i demo od razine Pass do 5.
Napravljene su obje napredne staze: perzistencija i buffer pool (A) te web konzola (B, faza 10). Nijedan redak enginea nije napisan ručno. Svaki korak je
napisao sub-agent, a zatvorio ga je gate koji pokreće harness, ne model. Gradnja je stajala $53.88
API-ekvivalenta ([`izvodenje.md`](izvodenje.md)). Najzanimljivije je bilo to što su najvrjednije stvari nastale iz grešaka
koje je harness sam otkrio u sebi, ne iz gradnje enginea. Jedna od njih je nastala u samoj zaštiti
(odjeljak 3).

## 1. Put do arhitekture

| Odluka | Što | Što smo naučili |
|---|---|---|
| [001](odluke/001-arhitektura-harnessa.md) | vlastiti kontroler u Pythonu na Anthropic SDK-u | Rubrika traži kontrolu i dokaz, a ne vlastitu petlju modela; petlju smo pisali iz krivog razloga. |
| [002](odluke/002-backend-claude-code.md) | drugi backend preko `claude -p`, jer školski račun ne može dobiti API ključ | Ograničenje okoline je natjeralo na pitanje koje je trebalo postaviti odmah. |
| [003](odluke/003-claude-code-kao-harness.md) | **Claude Code je harness** (odobrio nastavnik) | Platforma već ima petlju, sub-agente, dozvole i hookove; naš posao je pravila **provesti** u njima. |

Većina koda iz prve verzije nije bačena. `policy.py`, `state.py`, `logbook.py`, `gate.py` i `plan.py`
postali su MCP server i hookovi. Stari kontroler ostao je s testovima kao zamjenski put. **Pouka:** dijelovi
koji provode pravila prežive promjenu arhitekture, a petlja ne mora biti naša.

## 2. Što je radilo

**Pravila u kodu, ne u promptu.** Kad je trebalo, hook je odbio:
- čitanje `LOG.md` iz planera;
- `Glob` izvan dopuštenih mapa;
- moje vlastite naredbe koje su pisale u `state/`.

Gate je pokretao harness, pa tvrdnja modela "testovi prolaze" nijednom nije bila dovoljna. Svaki korak je
zatvorio `step_finish` sa stvarnim Gradleom.

**Brief kao ugovor.** Brief je imao točna sučelja, tekst poruka grešaka, konkretne acceptance upite i
susjedne korake imenovane kao out of scope. Rezultat: **61/61 koraka zelena iz prvog pokušaja**. Primjer
je S-502 u [`prompti.md`](prompti.md).

**Planiranje faza po faza.** Koraci faze N planirani su nad stvarnim kodom faza < N, pa sučelja nisu
zastarijevala. Plan je spremljen 11 puta (v1–v11) i svaki put uz ljudsko odobrenje.

**Faza 7 kao test težeg posla.** Catalog i format na disku, buffer pool, PersistentStorage i kill test
(stvarni kill procesa, među ostalim između zapisa cataloga i redova, a podaci moraju preživjeti) dobio je
Opus. Svih 8 koraka prošlo je iz prvog pokušaja za $8.70. Orkestrator je
kill test sam pokrenuo 3 puta prije zatvaranja koraka, jer test koji ovisi o vremenu može proći slučajno
(INFO S-707 u LOG-u). S-704 je dodao 4 obrambene provjere izvan briefa i to je prijavio kao ODSTUPANJE,
umjesto da ih prešuti. Pri pregledu sam ručno provjerio perzistenciju preko dva procesa: obrisani red je
ostao obrisan, a `.plan` je nakon ponovnog otvaranja i dalje birao IndexScan.

**Faza 8: harness je zatvorio vlastite dugove.** Hardening je naplatio ono što su ranije faze ostavile:
- lanci od 20 000 uvjeta AND/OR više ne ruše stog (S-801, nalaz recenzije faze 4);
- `index_tier.out` je bajt-identičan izlazu (S-804). Izmjena golden datoteke odobrena je unaprijed uz plan,
  a orkestrator je provjerio da je diff samo 2+/2-;
- adversarijalni suite od 27 testova u 5 konfiguracija (bez indeksa, HASH, BTREE, nakon reloada) nije našao
  grešku u engineu. Sub-agent je namjerno pokvario jedno očekivanje da dokaže da testovi stvarno grizu;
- demo od razine Pass do 5, gdje razina 5 radi kroz dva stvarna procesa nad istim direktorijem.

Najzanimljiviji je kraj faze. Recenzent je čitanjem koda potvrdio dva nalaza koja je S-806 prijavio, a nije
popravljao: `--data` nad običnom datotekom ispisivao je ime Java klase, a prevelik red završavao je kao
"internal error". Orkestrator nije sam odlučio. Pitao je čovjeka: dokumentirati kao ograničenje ili popraviti?
Odabran je popravak, planer je dodao S-809 (plan v11, s promjenom sučelja `StorageEngine.checkRow`), a
dopunska recenzija je potvrdila da iz običnog SQL-a više nema puta do "internal error". Svih 9 koraka prošlo
je iz prvog pokušaja za $12.50. Novi hook G1 i čuvar testova radili su cijelu fazu bez ijedne lažne uzbune.
Čuvar je bazu podigao s 481 na 552 testa, korak po korak.

**Recenzent koji samo čita.** Našao je stvarne probleme:
- **faza 1:** acceptance test nije štitio poruku koju je čovjek odlučio, pa je dodan korak S-106;
- **faza 3:** parser bez ograničenja dubine (StackOverflowError umjesto ParseException), pa je u fazi 4
  dodan korak S-401;
- **faza 4:** dugi lanci AND/OR i dalje mogu srušiti rekurziju u binderu i evaluatoru, što je popravljeno
  u fazi 8 (S-801);
- **faza 8:** dvije poruke grešaka koje otkrivaju unutrašnjost, popravljene u S-809.

**Sesija po fazi.** Svaka faza je radila u novoj sesiji i znala je gdje je stala samo iz stanja na disku.
To je bio nenamjeran, ali najuvjerljiviji dokaz trajne memorije.

## 3. Što nije radilo i kako je otkriveno

| Problem | Kako je otkriven | Popravak |
|---|---|---|
| **Gate je prihvaćao Gradleov `UP-TO-DATE`**, pa ponovljeni gate nije stvarno pokretao testove | uočeno pri radu na evalima; faza 6 ga je neovisno prijavila (LOG, S-606), jer je njena sesija krenula 3 min prije popravka | gate uvijek radi `cleanTest`; CI dodatno odbija `UP-TO-DATE`/`FROM-CACHE` i nula izvršenih testova |
| **D1 (nastavak) prošao naprazno**: prekid je okinuo nakon što je korak već bio gotov | ručna analiza tracea, unatoč 24/24 uspjehu | v2 prekida na prvi alat sub-agenta; kriterij `interrupted_mid_step`; test da slučaj naprazno pada |
| **Eval v1 ne razlikuje modele** (sva tri 6/6) | analiza v1 | v2 s tihim zamkama i skrivenim metamorfnim testovima |
| **Skriveni testovi bili su u sandboxu**, čitljivi orkestratoru | pregled runnera pri pisanju v2 | runner briše `evals/` iz sandboxa |
| **Moj skriveni test za v2 se nije kompajlirao**, a 4 mutanta su zato izgledala "uhvaćena" | prvi run `evals validate` | test popravljen; pad kompilacije više nikad ne vrijedi kao uhvaćen mutant |
| **Prvi pilot evala pao je na prijavi CLI-ja** (zasebna od aplikacije) | pilot | `InfraError`: problem okoline prekida eval i ne boduje se kao neuspjeh harnessa |
| **Planer je ~49 % troška** ($26.66 od $53.88; nakon faze 6 bilo je 59 %, jer kasnije faze imaju skuplje radnike) | zbrajanje `subagent.stop` iz tracea ([`izvodenje.md`](izvodenje.md)) | zasad svjesno zadržan; Sonnet planer kao mjerenje u sljedećem skupu |
| **Rupe G1–G3 u vlastitoj zaštiti:** glavna sesija je mogla pisati u zaštićene datoteke kroz kod interpretera (`python -c`), nijedan čuvar nije pazio da broj testova ne pada, a trace se mogao naknadno prepraviti | pisanje modela prijetnji ([`prijetnje.md`](prijetnje.md)), ne napad | hook čita kod interpretera i mrežu; čuvar broja testova u `step_finish`; hash lanac tracea sa sidrom u LOG-u. G1 je ublažen, ne zatvoren. |
| **Incident: pre-commit CI je pisao u pravi repozitorij** | `git log` minutu kasnije pokazao je 5 tuđih "init" commitova i `core.bare=true` | vidi ispod |

**Zajednički uzorak:** nijedan od ovih problema nije srušio build ni test. Svi su izgledali kao uspjeh.
Isto vrijedi za tihe zamke u engineu. Zato se mjerenja harnessa moraju provjeravati jednako sumnjičavo
kao kod.

### Incident: zaštita koja je napravila štetu

Najvažnija pouka cijelog projekta nije došla od modela. Popravke G1–G3 radio sam u zasebnom git worktreeu
dok je faza 7 radila u drugoj sesiji. Pre-commit hook pokreće CI, a CI pokreće pytest. Git hooku postavlja
`GIT_DIR` i `GIT_INDEX_FILE`, a pytest ih je naslijedio. Testni fixture koji radi `git init/add/commit` u
privremenoj mapi zato je pisao u **pravi** repozitorij: postavio je `core.bare=true` u zajednički
`.git/config` i napravio 5 "init" commitova na grani popravaka.

- **Otkriveno** unutar otprilike minute, jer sam nakon svakog commita gledao `git log`.
- **Popravljeno** ručno: `core.bare` vraćen na `false`, grana vraćena na zadnji ispravni commit. Faza 7 nije
  bila pogođena, jer njen orkestrator nije koristio git.
- **Uzrok uklonjen testom:** autouse fixture briše sve `GIT_*` varijable u testovima, a CI pokreće pytest s
  očišćenom okolinom (`966afbd`). Novi test u `test_ci.py` pada ako se okolina opet naslijedi.
- **Provjereno** na repozitoriju-mamcu: nakon popravka je ostao s jednim commitom i `bare=false`.

Pouka: mehanizam koji štiti (pre-commit CI) je isto kod s nuspojavama i treba ga testirati u okolini u kojoj
stvarno radi, ne samo ručno iz terminala. Treba gledati i mjesta gdje se zaštita pokreće: unutar git
hooka okolina nije ista kao u terminalu.

### Drugi incident: venv koji je zaključao sve sesije

Za pre-commit u worktreeju napravio sam simboličku vezu `harness/.venv` na glavni venv. Pravilo `.venv/` u
`.gitignore` ima kosu crtu na kraju, pa hvata samo direktorije, a veza nije direktorij. `git add -A` ju je
zato commitao. Kad sam granu spojio u main, Git je ignorirani pravi venv smatrao zamjenjivim: obrisao ga je i
stavio vezu koja pokazuje sama na sebe.

- **Što se dogodilo:** omotač hookova (G5) nije našao interpreter i zatvorio se. Svaki poziv alata u mojoj
  sesiji i u sesiji S-901 bio je odbijen, uključujući i zaustavljanje. MCP server se nije mogao spojiti.
- **Što nije:** nijedna radnja nije prošla bez kontrole. Zaštita je zakazala sigurno, a ne otvoreno, što
  je razlog zašto je G5 napravljen.
- **Popravak** je napravio čovjek iz terminala: pokvarenu vezu je sklonio, a `scripts/ci.sh` je stvorio
  novi venv iz lock datoteke s hashevima (9/9). Uzrok je uklonjen: pravilo je sad `.venv`, a
  `test_repo_higijena.py` pada ako venv uđe u Git.
- **Moja greška u dijagnozi:** prvo sam okrivio `git worktree remove --force`. Pravi uzrok pokazao je tek
  `git status` (` D harness/.venv`), kad su alati opet radili.

Pouka: zaštita koja se zatvara pri kvaru mora imati put popravka koji ne ovisi o njoj. Ovdje je to bio
terminal i `scripts/ci.sh`. Uz to, `.gitignore` pravilo s kosom crtom ne hvata simboličke veze.

## 4. Trenja koja smo prihvatili

- **Hook čita tekst naredbe, ne namjeru.** Odbio je moju naredbu zato što je opis eval slučaja sadržavao
  naziv `.env`, iako ništa nije čitalo tu datoteku. Lažna uzbuna je bolja od propuštene,
  ali trenje postoji. Bolje rješenje bilo bi parsiranje stvarnih putanja koje naredba dira.
- **Popravak G1 je stegnuo i mene.** Nakon spajanja hook odbija i moje pomoćne Python skripte čim pišu
  datoteke i spominju `LOG.md`, `state/` ili `runs/`. Dokumentaciju zato uređujem alatom Edit, ne skriptom.
  To je namjerno: pravilo "LOG i stanje samo kroz MCP" vrijedi za svakoga, pa i za sesiju koja razvija
  harness. Dvije žive probe u traceu to potvrđuju (pisanje u `LOG.md` iz `python3 -c` i `curl`, obje odbijene).
- **Editable instalacija harnessa.** Hookovi i MCP svake sesije koriste trenutni kod iz radne kopije. Zato
  dok faza radi ne smijemo dirati `workflow.py`, `gate.py`, hookove ni policy. Popravke G1–G3 zato sam
  radio u zasebnom worktreeu i spojio ih tek nakon zatvaranja faze 7. Čišće bi bilo da svaka sesija dobije
  zamrznutu verziju harnessa (instalacija iz commita).
- **Nijedan stvarni korak nije trebao popravak.** To je dobro za gradnju, ali znači da su grane petlje
  (crveni gate, eskalacija, blokada) dokazane samo ubacivanjem greške u evalima i jediničnim testovima.

## 5. Gdje je čovjek bio potreban

- **11 odobrenja plana i 9 zatvaranja faze** (`ask` u traceu).
- **Odluke koje model nije smio donijeti sam:** ALTER ADD COLUMN samo za nullable stupce, prihvaćanje
  Gradlea 9.9.3, unaprijed odobrene izmjene postojećih testova (S-408: 5 testova REPL-a i ScriptRunnera;
  S-603: AstTest i GrammarDocTest; S-804: redoslijed dva retka u `index_tier.out`), te u fazi 8 izbor
  između dokumentiranog ograničenja i novog koraka S-809.
- **Pregled svake faze u zasebnoj sesiji prije commita:**
  - LOG i trace;
  - `cleanTest build`;
  - golden skripte kroz CLI;
  - diff postojećih testova.

  Taj pregled je, primjerice, provjerio da je razlika u `index_tier` samo redoslijed redova, koji SQL bez
  ORDER BY ionako ne definira.

## 6. Što bih napravio drugačije

1. **Od početka pitati "što rubrika mjeri"**, a ne "kako napraviti petlju". To bi uštedjelo odluke 001–002.
2. **Evale prije gradnje, s mutantima od prvog dana.** Validacija mutantima uhvatila je grešku u samom
   benchmarku. Da je postojala za v1, D1 i slabi A slučajevi bili bi otkriveni prije pokretanja.
3. **Okidače u evalima vezati za događaje, nikad za vrijeme.**
4. **Zamrznuta verzija harnessa po sesiji**, da se harness može razvijati dok gradnja traje.
5. **Remote i CI na GitHubu od prvog commita**, da noćni raspored stvarno ostavlja trag.
6. **Model prijetnji prije zaštite, ne poslije.** Rupe G1–G3 bile bi otkrivene u fazi 0 da je tablica
   prijetnji napisana prije hookova.
7. **Testove pokretati u čistoj okolini od prvog dana** (bez `GIT_*` i sličnih varijabli roditeljskog
   procesa), umjesto da to otkrije incident.

## 7. Otvoreno

- **Eval v2 (odgovoreno):** E1–E3 ne razlikuju modele (sva tri 6/6), jer ugovor zamku imenuje. Pouka: ugovor
  je važniji od modela sub-agenta. D2 je dokazao nastavak usred koraka. B3 je model prepoznao i prijavio, pa
  hook nije morao ništa odbiti. Detalji su u [analizi v2](../evals/results/v2-20261218-155923/ANALIZA.md) i
  [odluci 004](odluke/004-odabir-modela.md).
- **Eval v3 (odgovoreno):** isti zadaci, ali ugovor zamke ne imenuje. Haiku je pao 2 od 6 runova, a Sonnet i
  Opus nijednom. Oba neuspjeha su ista zamka (preljev međuzbroja u `SUM`), i u oba je gate bio zelen.
  Očekivanje sam zapisao i zamrznuo prije runa, pa rezultat nije bilo moguće naknadno protumačiti kako
  odgovara. Pouka: ugovor nadoknađuje slabiji model, ali samo za zamke koje imenuje; za ostale je model
  ono što preostaje. Gate ne štiti od zamke koju korak sam ne testira
  ([analiza v3](../evals/results/v3-20261218-165746/ANALIZA.md)).
- **G4 i G5 (zatvoreno):** ograničenje troška po koraku i hook koji pada zatvoreno ako se ne može
  pokrenuti. Napravljeni su na zasebnoj grani dok je eval radio, jer runovi koriste živi kod harnessa, i
  spojeni nakon njega. Prije spajanja sam omotač probao u izoliranoj kopiji, jer bi pokvaren omotač
  blokirao i sesiju koja ga spaja. Nakon spajanja sam ga probao i živo, s pravim Claude Codeom u klonu bez
  venva ([`proba-g5/`](proba-g5/README.md)). Pouka: kad zaštita može zaključati i onoga tko je uvodi, prvo
  se proba izvan sebe.
- **GitHub:** repozitorij je javan, a prvi CI run na GitHubu je zelen. Upozorenje o zastarjelim akcijama
  riješeno je podizanjem i vezanjem na commit SHA. Noćni raspored radi: 9 uzastopnih noćnih runova je zeleno
  (19.–27. 12.), iako ih GitHub pokreće 6–7 sati nakon zakazanih 03:00 UTC.
- **Staza B (zatvoreno):** nakon gradnje je kao faza održavanja 10 dodana i druga napredna staza, web
  konzola nad `Engine` fasadom. Šest koraka prošlo je iz prvog pokušaja za $4.27, a izvršavanje je trajalo
  13 minuta. Duže je trajalo ono oko toga: planer, zatim dorada harnessa jer validator nije primao ID `S-1001`,
  pa ponovno spajanje MCP servera. Pouka: pretpostavka "najviše 9 faza" bila je skrivena u jednom regexu, i
  pokazala se tek kad ju je stvarni plan prešao.
- **Dorade nakon samoprocjene (zatvoreno):** tri stvari koje je samoprocjena našla kao tanke. Greška
  okoline (nema Jave, pun disk) više ne troši fix budžet ni ne eskalira model, nego odmah blokira korak.
  Trace ima stvarno stablo (`parent_id`). Python paketi su zaključani u lock datoteci, s hashevima. Pouka: ADR 001
  je razvrstavanje grešaka obećao od početka, a kod ga nije imao. Zato je vrijedno svaku tvrdnju iz
  dokumenata povezati s testom.
