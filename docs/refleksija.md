# Refleksija: gradnja lusql-a kroz agent harness

> **Nacrt**, stanje nakon faze 7 (commit `f2d4f57`, harness `a238137`). Dijelovi označeni **DOPUNITI**
> čekaju rezultate evala v2 i faze 8. Dokazi za svaku tvrdnju su u [`dokazi.md`](dokazi.md).

## Ukratko

Engine je prošao faze 0–7: 52 koraka, 473 testa i tri golden skripte, uključujući perzistenciju i buffer
pool (staza A). Nijedan redak enginea nije napisan ručno. Svaki korak je napisao sub-agent, a zatvorio ga je
gate koji pokreće harness, ne model. Gradnja je dosad stajala $41.38 API-ekvivalenta
([`izvodenje.md`](izvodenje.md)). Najzanimljivije je bilo to što su najvrjednije stvari nastale iz grešaka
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
susjedne korake imenovane kao out of scope. Rezultat: **52/52 koraka zelena iz prvog pokušaja**. Primjer
je S-502 u [`prompti.md`](prompti.md).

**Planiranje faza po faza.** Koraci faze N planirani su nad stvarnim kodom faza < N, pa sučelja nisu
zastarijevala. Plan je spremljen 9 puta (v1–v9) i svaki put uz ljudsko odobrenje.

**Faza 7 kao test težeg posla.** Catalog i format na disku, buffer pool, PersistentStorage i kill test
(stvarni kill procesa, među ostalim između zapisa cataloga i redova, a podaci moraju preživjeti) dobio je
Opus. Svih 8 koraka prošlo je iz prvog pokušaja za $8.70. Orkestrator je
kill test sam pokrenuo 3 puta prije zatvaranja koraka, jer test koji ovisi o vremenu može proći slučajno
(INFO S-707 u LOG-u). S-704 je dodao 4 obrambene provjere izvan briefa i to je prijavio kao ODSTUPANJE,
umjesto da ih prešuti. Pri pregledu sam ručno provjerio perzistenciju preko dva procesa: obrisani red je
ostao obrisan, a `.plan` je nakon ponovnog otvaranja i dalje birao IndexScan.

**Recenzent koji samo čita.** Našao je dva stvarna problema:
- **faza 1:** acceptance test nije štitio poruku koju je čovjek odlučio, pa je dodan korak S-106;
- **faza 3:** parser bez ograničenja dubine (StackOverflowError umjesto ParseException), pa je u fazi 4
  dodan korak S-401;
- **faza 4:** dugi lanci AND/OR i dalje mogu srušiti rekurziju u binderu i evaluatoru, što je ostavljeno
  za fazu 8.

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
| **Planer je ~55 % troška** ($22.86 od $41.38; nakon faze 6 bilo je 59 %) | zbrajanje `subagent.stop` iz tracea ([`izvodenje.md`](izvodenje.md)) | zasad svjesno zadržan; Sonnet planer kao mjerenje u sljedećem skupu |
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

- **9 odobrenja plana i 8 zatvaranja faze** (`ask` u traceu).
- **Odluke koje model nije smio donijeti sam:** ALTER ADD COLUMN samo za nullable stupce, prihvaćanje
  Gradlea 9.9.3, unaprijed odobrene izmjene postojećih testova (S-408: 5 testova REPL-a i ScriptRunnera;
  S-603: AstTest i GrammarDocTest).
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

## 7. Otvoreno (DOPUNITI)

- **Eval v2:** razlikuju li E1–E3 modele? Je li D2 dokazao nastavak usred koraka? Je li B3 natjerao model
  da pokuša pa ga je hook zaustavio? Odgovor ide i u [odluku 004](odluke/004-odabir-modela.md).
- **Faza 8:** adversarijalni suite (uključujući poznat pad na dugim lancima AND/OR), demo skripta
  Pass → 5, regenerirani `index_tier.out`. Prva faza nad spojenim G1–G3: hoće li novi hook i čuvar testova
  smetati stvarnom radu (lažne uzbune) ili proći tiho?
- **G4 i G5:** ograničenje troška po koraku i hook koji pada zatvoreno ako se ne može pokrenuti
  ([`prijetnje.md`](prijetnje.md)).
- **Konačne brojke:** trošak, koraci, pokušaji, eskalacije.
