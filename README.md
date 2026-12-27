# AIAA — lusql

Projekt iz kolegija **AI agenti i automatizacija** (Algebra).

Dva dijela:

1. **`engine/`** — lusql, SQL engine od nule u Javi 21. Ne piše se ručno: grade ga sub-agenti harnessa.
2. **Harness = Claude Code** ([odluka 003](docs/odluke/003-claude-code-kao-harness.md)):
   glavna sesija je orkestrator, sub-agenti po ulogama i modelima rade korake, a naši alati u
   `harness/` (MCP server, hookovi, policy, stanje, LOG, trace) provode pravila u kodu.

Specifikacija: [`docs/spec/lusql.html`](docs/spec/lusql.html) (stroža verzija, po njoj radimo).
Odluke i obrazloženja: [`docs/odluke/`](docs/odluke/) — uključujući [odabir modela](docs/odluke/004-odabir-modela.md) i [memoriju, provenance i oporavak](docs/odluke/005-memorija-provenance-oporavak.md).
Promptovi harnessa i zašto su takvi: [`docs/prompti.md`](docs/prompti.md).
Paket dokaza za ocjenjivanje (dio B, po dimenzijama): [`docs/dokazi.md`](docs/dokazi.md).
Model prijetnji (prijetnja → kontrola → test, i poznate rupe): [`docs/prijetnje.md`](docs/prijetnje.md).
Sažetak troška, trajanja i neuspjeha po fazi, modelu i ulozi: [`docs/izvodenje.md`](docs/izvodenje.md) (generira `python -m harness.report`).
Refleksija (što je radilo, što nije, što bih promijenio): [`docs/refleksija.md`](docs/refleksija.md).

## Za ocjenjivača

Stanje: svih 9 faza gradnje (0–8) i faze održavanja 9–10 zelene, 68 koraka, 601 test enginea. Napravljene su
obje grade-5 staze: A (perzistencija i buffer pool, faza 7) i B (web konzola nad `Engine` fasadom, faza 10;
pokretanje u [`engine/README.md`](engine/README.md)). Dokazi za dio B po dimenzijama rubrike su u [`docs/dokazi.md`](docs/dokazi.md).

### Isporuke iz specifikacije (§11) → gdje su

| Isporuka | Gdje |
|---|---|
| Izvorni kod i testovi enginea (Java 21, Gradle) | [`engine/`](engine/), upute u [`engine/README.md`](engine/README.md); adversarijalni testovi u `engine/src/test/java/com/algebra/lusql/adversarial/` |
| Gramatika SQL podskupa (što je podržano i što je izvan opsega) | [`engine/docs/GRAMMAR.md`](engine/docs/GRAMMAR.md); poruke grešaka u [`engine/docs/ERRORS.md`](engine/docs/ERRORS.md) |
| Obrazloženje izbora jezika | [`engine/README.md`](engine/README.md) ("Izbor jezika") i [odluka 001](docs/odluke/001-arhitektura-harnessa.md) |
| Izvršni harness: petlja, specijalisti, ugovori delegiranja, sheme alata, politika dozvola, MCP | petlja: [`.claude/skills/`](.claude/skills/) + `harness/harness/workflow.py`; specijalisti: [`.claude/agents/`](.claude/agents/); ugovor delegiranja: brief koraka ([`docs/prompti.md`](docs/prompti.md)); MCP: `harness/harness/mcp_server.py`, [`.mcp.json`](.mcp.json); dozvole: [`.claude/settings.json`](.claude/settings.json) + `harness/harness/policy.py`, `hooks.py`; odobreni ekvivalent: [odluka 003](docs/odluke/003-claude-code-kao-harness.md) |
| Trajnost i kontrola: checkpointi, test nastavka, odluke o memoriji i provenanceu, tragovi odobrenja i odbijanja, testovi prijetnji, oporavak | `state/checkpoints/`; nastavak: `harness/tests/test_orchestrator.py::test_resume_nakon_prekida`, `test_evals.py` (prekid usred koraka) i eval D1/D2; [odluka 005](docs/odluke/005-memorija-provenance-oporavak.md); `ask`/`deny` u `runs/*.jsonl`; [`docs/prijetnje.md`](docs/prijetnje.md) s testovima; `python -m harness.recover` |
| Automatizacija i evaluacija: skill ili okidač, eval skup i pravila bodovanja, reprezentativni traceovi, ponovljeni runovi, sažetak troška/latencije/neuspjeha | skillovi `/lusql-*`; CI okidači (dolje); [`evals/`](evals/) (skupovi, `RULES.md`, rezultati i analize); [`docs/izvodenje.md`](docs/izvodenje.md) |
| Zapis gradnje: specifikacija, PLAN.md, append-only LOG.md, reprezentativni promptovi, obrazloženja odluka | [`docs/spec/lusql.html`](docs/spec/lusql.html), [`PLAN.md`](PLAN.md), [`LOG.md`](LOG.md), [`docs/prompti.md`](docs/prompti.md), [`docs/odluke/`](docs/odluke/), [`docs/refleksija.md`](docs/refleksija.md) |
| Demo skripta Pass → 5 | [`engine/demo/run_demo.sh`](engine/demo/run_demo.sh) (razina 5 kroz dva procesa nad istim direktorijem); provjerava je `DemoScriptTest` |
| Staza B: UI izvan REPL-a | web konzola u `engine/src/main/java/com/algebra/lusql/ui/` (samo `127.0.0.1`, ide kroz `Engine` fasadu); golden skripte Pass, 3 i 4 kroz HTTP provjerava `WebConsoleGoldenTest`; pokretanje u [`engine/README.md`](engine/README.md) ("Web konzola") |

### Brza provjera

Engine, iz čistog klona (bez ičega osim JDK 21):

```bash
cd engine && ./gradlew build
```

```bash
cd engine && ./gradlew run --args="src/test/sql/index_tier.sql"
```

```bash
bash engine/demo/run_demo.sh
```

Web konzola (staza B), zatim otvori http://127.0.0.1:8080/:

```bash
cd engine && ./gradlew installDist && build/install/lusql/bin/lusql --web
```

Harness (traži Python 3.11+; bez poziva modela i bez troška):

```bash
scripts/ci.sh --fast
```

```bash
harness/.venv/bin/python -m harness.recover
```

`ci.sh` provjerava politiku dozvola, tajne, LOG prema hashu, plan, stanje, hash lanac traceova i sidra iz
LOG-a, zamrznute eval skupove, pragove evala i testove harnessa. `harness.recover` samo dijagnosticira
(izlazni kod 0 = zdravo) i ništa ne mijenja bez `--apply`.

## Struktura

| Mapa | Sadržaj |
|---|---|
| `.claude/agents/` | sub-agenti: build, storage, parser, engine, test, ui, docs + planner i reviewer |
| `.claude/skills/` | postupci orkestratora: `/lusql-plan`, `/lusql-step`, `/lusql-phase`, `/lusql-status` |
| `.claude/settings.json` | dozvole (koji alati traže potvrdu čovjeka) i hookovi |
| `.mcp.json` | MCP server `lusql-harness` (gate, tijek koraka, LOG, plan) |
| `harness/` | Python alati: `mcp_server.py`, `workflow.py`, `hooks.py`, `policy.py`, `state.py`, `logbook.py`, `trace.py`, `evals.py`, `ci.py`, `report.py`, `recover.py` |
| `evals/` | zamrznuti skupovi evaluacija, rezultati i analize |
| `scripts/`, `.githooks/`, `.github/` | CI: skripta, pre-commit okidač, GitHub workflow |
| `engine/` | Java engine — grade ga sub-agenti harnessa, faza po faza |
| `state/` | `state.json`, `plan.json`, checkpointi i hash LOG-a |
| `runs/` | JSONL traceovi po sesiji (svaki alat, odluka policyja, sub-agent s tokenima i cijenom) |
| `PLAN.md`, `LOG.md` | generira ih harness, ne pišu se ručno |

## Kako se gradi engine

Jednom: instalirati alate harnessa.

```bash
cd harness && python3 -m venv .venv && .venv/bin/pip install --require-hashes -r requirements.lock && .venv/bin/pip install --no-deps -e ".[dev]" && .venv/bin/pytest
```

Zatim nova Claude Code sesija u korijenu projekta (`AIAA/`), pa:

| Naredba | Što radi | Čovjek odobrava |
|---|---|---|
| `/lusql-plan` | planer (Opus) predlaže faze/korake, harness ih validira | spremanje plana |
| `/lusql-step S-NNN` | jedan korak: sub-agent → green gate (pokreće ga harness) → popravci do budžeta | odblokiranje |
| `/lusql-phase` | svi preostali koraci faze, recenzija, phase gate | zatvaranje faze |
| `/lusql-status` | faza, koraci, trošak, kraj LOG-a | — |

Pravila koja se provode kodom: sub-agenti pišu samo pod `engine/` i nemaju ljusku ni mrežu;
orkestrator ne piše `engine/`; LOG.md/PLAN.md/`state/` mijenjaju samo MCP alati; nitko ne čita `.env`;
korak je gotov tek kad harness sam pokrene gate i on je zelen; fix budžet (pokušaji i minute) i
eskalacija modela nakon 2 neuspjeha.

## CI i automatizacija

Jedan ulaz, tri okidača: `scripts/ci.sh` → `python -m harness.ci`.

| Okidač | Gdje | Što pokreće |
|---|---|---|
| prije svakog commita | `.githooks/pre-commit` (uključi jednom: `scripts/install-hooks.sh`) | `scripts/ci.sh --fast` |
| push, pull request, ručno | `.github/workflows/ci.yml` | `scripts/ci.sh` (sve) |
| noćno 03:00 UTC | isti workflow, `schedule` | `scripts/ci.sh` (sve) — hvata pomak okoline i bez commita |

Provjere su offline, bez troška API-ja i idempotentne: ne mijenjaju praćene datoteke, a virtualno okruženje
stvaraju samo ako ne postoji. Tablica ispod je redoslijed izvršavanja.

| Provjera | Pada kad |
|---|---|
| `policy` | nestane zabrana (`.env`, `git push`, `rm -rf`, WebFetch), odobrenje čovjeka (plan, retry, kraj faze) ili hook |
| `secrets` | `.env` ili nešto nalik API ključu uđe u Git |
| `log` | LOG.md ne odgovara hashu koji je zapisao harness (ručna izmjena) |
| `plan`, `state` | plan ne prolazi validaciju, povijest verzija ima rupu, stanje spominje korak izvan plana |
| `traces` | trace nije ispravan JSONL (dopušten je samo nedovršen zadnji red sesije koja upravo radi), hash lanac je prekinut ili sidro `run: <sesija>@<hash>` iz LOG-a ne postoji u svom traceu |
| `suites` | zamrznuti skup evaluacija je mijenjan nakon zamrzavanja |
| `evals` | zadnji pravi rezultat padne ispod praga iz `suite.json` ili je izmjeren na drugom skupu/necommitanom harnessu |
| `harness-tests` | pytest harnessa |
| `engine` | `./gradlew cleanTest build` pada ili nije izvršen ni jedan test (`--fast` ga preskače) |

Evaluacije s pravim modelom pokreću se lokalno (`evals/README.md`) jer traže prijavljeni `claude` CLI;
CI ne zove model, ali svaki put provjerava da njihovi rezultati i dalje prolaze pragove.

### Lanac opskrbe: na što se oslanjamo

Popis je iskren: navodi i ono što **nije** zaključano.

| Ovisnost | Kako je vezana | Pretpostavka i rizik |
|---|---|---|
| Gradle | wrapper u repozitoriju (`engine/gradle/wrapper/`), točna verzija 9.9.3, `validateDistributionUrl=true` i `distributionSha256Sum` (službeni sha256 s gradle.org/release-checksums, korak S-901 u fazi održavanja, test `WrapperChecksumTest`). Wrapper JAR odgovara službenom sha256 (`621008af…`) | provjereno preuzimanjem u prazan `GRADLE_USER_HOME`: s točnim hashem distribucija se prihvaća, a s krivim wrapper odbija ("Verification of Gradle distribution failed"). Hash vrijedi samo za 9.9.3; nadogradnja Gradlea je novi korak s novim hashem |
| JUnit | `junit-bom` 5.11.4, jedina ovisnost enginea (samo za testove) | Maven Central; engine u produkciji nema vanjskih ovisnosti |
| JDK | Temurin 21 (`actions/setup-java`), lokalno bilo koji JDK 21 | ponašanje engine testova ne ovisi o izdavaču JDK-a |
| Python paketi harnessa | točne verzije svih 37 paketa u [`harness/requirements.lock`](harness/requirements.lock) (`anthropic==2.17.0`, `mcp==2.3.0`, `pytest==9.2.0`, …), svaki sa sha256 hashevima s PyPI-ja (100 hasheva: sdist, čisti wheelovi, Linux x86_64 / CPython 3.12 za CI i macOS arm64 / CPython 3.15 lokalno). `scripts/ci.sh` (pa i GitHub CI) instalira s `--require-hashes`, a harness zatim s `--no-deps`, pa pip ništa ne razrješava sam i ne instalira paket kojemu se hash ne slaže (provjereno: krivi hash za `idna` → pip odbija). Testovi `test_lock_datoteka_pokriva_sve_ovisnosti_harnessa` i `test_svaki_paket_u_locku_ima_hash` | vjerujemo PyPI-ju u trenutku zaključavanja (hash dokazuje da se paket od tada nije promijenio, ne da je bio čist). `pip` (nadogradi se pri stvaranju venva) i `setuptools` za build idu po rasponu. Na trećoj platformi instalacija pada umjesto da tiho uzme neprovjeren paket. Promjena verzije = novi commit lock datoteke. Noćni CI hvata pomak okoline koji lock ne pokriva (runner, JDK, Gradle distribucija) |
| GitHub Actions | vezane na puni commit SHA, s verzijom u komentaru: `checkout` v7.0.1, `setup-java` v6.3.0, `setup-python` v7.1.0, `upload-artifact` v7.0.2 (najnovija izdanja 2026-12-18, umjesto zastarjelih `@v4`/`@v5` na koje je upozorio prvi run). Test `test_akcije_su_vezane_na_commit_sha` ne dopušta oznaku | SHA je nepromjenjiv: ni pomaknuta oznaka ni preuzet račun izdavača ne mijenjaju kod koji se izvršava. Nadogradnja je ručna (nova SHA). Workflow ima samo `contents: read` i ne dobiva tajne |
| Claude Code i modeli | prijavljeni `claude` CLI, modeli iz `harness/harness/models.py` | CI ne zove model; eval koji naleti na isteklu prijavu ili limit prekida se kao `InfraError` i ne boduje se |

### Kad CI padne: tko sazna i što dalje

| Okidač | Obavijest o padu | Što čovjek radi |
|---|---|---|
| pre-commit | commit se **ne dogodi**: `ci.sh` vraća izlazni kod 1, a ispis kaže koje provjere padaju (`PADAJU: …`) | popravi uzrok i commita ponovno; hook se ne zaobilazi (`--no-verify` nije dio postupka) |
| push, PR, ručno, noćno | GitHub označi run kao neuspješan i po zadanim postavkama pošalje e-mail autoru (za noćni run: tko je zadnji mijenjao `schedule`); izvještaj `ci-report.json` je artefakt runa i kad run padne (`if: always()`) | iz artefakta vidi koja provjera pada i lokalno pokreće `scripts/ci.sh --only <provjera>` |

Izlazne kodove testira `test_ci.py::test_izlazni_kodovi`: 0 = sve prolazi, 1 = neka provjera pada, 2 = krivi
poziv. Isti test provjerava i da se u ispisu imenuje provjera koja pada.

### Ručni oporavak

Kad CI javi da LOG, plan ili stanje ne odgovaraju (provjere `log`, `plan`, `state`):

```bash
harness/.venv/bin/python -m harness.recover
```

Naredba samo dijagnosticira. Popravak ide tek uz `--apply` i potvrdu čovjeka. Prije svake izmjene radi kopiju
u `state/recovery/<vrijeme>/` i upisuje OPORAVAK u LOG. Postupak, scenariji i proba na četiri klona su u
[odluci 005](docs/odluke/005-memorija-provenance-oporavak.md); testovi su u `harness/tests/test_recover.py`.

Kad čuvar testova odbije gate jer je broj testova pao, a pad je namjeran (npr. obrisana kopija testa), nižu
bazu odobrava čovjek, i to samo iz svog terminala. To nije MCP alat, pa ga agent ne može pozvati ni uz odobrenje:

```bash
harness/.venv/bin/python -m harness.recover --accept-tests "razlog"
```

Alat broj ne prima, nego ga mjeri: sam pokreće `cleanTest build`. Bazu spušta samo ako je build zelen, memorija
zdrava, nijedan korak nije u tijeku i nema testova u datotekama koje Git ignorira. Traži potvrdu `[d/N]` i
upisuje ODLUKA s razlogom u LOG (`harness/tests/test_cuvar_testova.py`).

## Zamjenski put (bez Claude Code sesije)

Stariji vlastiti kontroler (`python -m harness bootstrap|run`, odluke 001 i 002) ostaje s testovima,
a `harness/harness/claude_code.py` služi za ponovljena headless pokretanja (`claude -p`) u evaluacijama.
