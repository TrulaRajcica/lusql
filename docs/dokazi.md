# Paket dokaza: dio B (harness)

Mapa za ocjenjivanje. Za svaku dimenziju dijela B navedeno je **gdje** je dokaz: datoteka, commit, upis u
LOG-u, događaj u traceu ili eval run. Navedeno je i što je još otvoreno. Sve brojke su izvučene iz repozitorija
(stanje nakon faze 8, commit `a83ab39`; harness s popravcima G1–G3, commit `a238137`) i mogu se ponoviti
naredbama na kraju.

**Kratko o arhitekturi:** harness je Claude Code ([odluka 003](odluke/003-claude-code-kao-harness.md)).
- **Orkestrator** je glavna sesija sa skillovima `/lusql-plan`, `/lusql-step` i `/lusql-phase`.
- **Sub-agenti** po ulogama su u `.claude/agents/`.
- **Pravila** provode hookovi i MCP server `lusql-harness`, odnosno naš Python u `harness/`.

| Gradnja | |
|---|---|
| faze | svih 9 faza gradnje (0–8) i faze održavanja 9–10 zelene i zatvorene uz ljudsko odobrenje; obje grade-5 staze: A (perzistencija i buffer pool, faza 7) i B (web konzola, faza 10) |
| koraci | 68 (61 gradnje + S-901 + S-1001..S-1006 održavanja), svi zeleni iz prvog pokušaja; svaki je prošao gate koji pokreće harness |
| testovi enginea | 601 (0 preskočenih; 552 na kraju faze 8 + 3 iz S-901 + 46 iz faze 10); tri golden skripte bajt-identične i kroz `./gradlew run` na čistom klonu |
| plan | 14 verzija, svaka odobrena od čovjeka (v12–v13: faza održavanja 9, v14: faza 10) |
| trace | 6 458 događaja u `runs/*.jsonl` (u commitu `a83ab39`): 9 sesija gradnje (po jedna za faze 0–8) + sesija u kojoj su građeni harness i evali; od `a238137` svaki događaj je ulančan hashom (1 186 u lancu, 9 sidara iz LOG-a potvrđeno) |
| stanje | 163 verzije s checkpointom (`state/checkpoints/`) |
| LOG | 124 upisa (68 koraka, 14 PLAN, 12 FAZA, 10 ODLUKA, 6 ODSTUPANJE, 14 INFO), append-only uz hash |
| trošak | $58.59 API-ekvivalenta (pretplata; gradnja $53.88, održavanje $4.71: faza 9 $0.44, faza 10 $4.27); po fazi, modelu i ulozi u [`izvodenje.md`](izvodenje.md) |

---

## 1. Plan (12)

| Što | Dokaz |
|---|---|
| Planer kao zaseban sub-agent (Opus), samo čita i ne sprema | [`.claude/agents/planner.md`](../.claude/agents/planner.md): `tools` bez Write/Edit/Bash |
| Plan je strojni (JSON) i validira se kodom, ne promptom | `harness/harness/plan.py` (shema + `check_step`: ID odgovara fazi, datoteke samo pod `engine/`, ovisnosti unatrag, model iz politike, budžeti 1–5 pokušaja / 5–30 min); MCP alat `plan_validate` |
| Svaki korak je izvršna specifikacija (sučelje, acceptance, out of scope, gate, fix budžet) | `state/plan.json`; primjer S-502 u [`prompti.md`](prompti.md#3-brief-koraka-stvarni-primjer-delegiranja-s-502-faza-5) |
| Rolling wave: koraci faze N planiraju se nad stvarnim kodom faza < N | `state/plan.json` → `history`: v1 = faze 0–8 + koraci faze 0; v2, v4–v10 = koraci po fazi; v9 je izabrao stazu A tek nakon faze 6 |
| Promjena plana traži čovjeka | `plan_save` je `ask` u `.claude/settings.json`; u traceu je 11 `ask` događaja za `plan_save`; LOG: 11 upisa "PLAN — Plan vN odobren" |
| Plan se mijenja na temelju nalaza | v3 dodaje S-106 nakon nalaza recenzije faze 1 (LOG: "ODSTUPANJE — Recenzija faze 1: PROBLEMI", pa S-106); v11 dodaje S-809 nakon recenzije faze 8 (dvije poruke grešaka s imenom Java klase odnosno "internal error"), uz promjenu sučelja `StorageEngine.checkRow` koju je čovjek odobrio |
| Čitljiva verzija | `PLAN.md` (generira ga harness, ne piše se ručno) |
| Održavanje nakon gradnje | kad je faza 8 zatvorena, plan smije dodati fazu održavanja (broj > 8, koraci S-9NN, S-10NN…), uz isto ljudsko odobrenje; `plan_save` je otvara, a korak ide istim tijekom (gate, fix budžet, phase gate). Faze iz specifikacije se ne otvaraju ponovno (`workflow._maintenance_phase`; `tests/test_odrzavanje.py`; uputa u [`/lusql-plan`](../.claude/skills/lusql-plan/SKILL.md)). Upotrijebljeno jednom: plan v12 otvorio je fazu 9 s korakom S-901 (hash Gradle distribucije), v13 je premjestio test iz paketa koji Git ignorira; S-901 PASS (Haiku, 1 pokušaj, $0.006), recenzija OK, faza 9 zatvorena uz odobrenje. Drugi put: plan v14 otvorio je fazu 10 (staza B, web konzola) sa 6 koraka. Validator prije toga nije primao četveroznamenkaste ID-ove; dorada `plan.py`/`mcp_server.py`/`workflow.py` (ID `S-(faza)(NN)`, sortiranje po fazi pa ID-u) ima test cijelog tijeka faze 10 u `tests/test_odrzavanje.py`. Svih 6 koraka PASS iz prvog pokušaja (5× Sonnet, 1× Haiku), recenzija OK s tri nalaza bez blokade (Host zaglavlje se ne provjerava; prekinuta veza ostaje bez odgovora; `Error` postaje 500), faza 10 zatvorena uz odobrenje |

**Otvoreno:** ništa bitno.

## 2. Petlja (16)

| Što | Dokaz |
|---|---|
| Petlja koraka: start → sub-agent → gate koji pokreće harness → popravak ili STOP | [`.claude/skills/lusql-step/SKILL.md`](../.claude/skills/lusql-step/SKILL.md); `harness/harness/workflow.py` (`step_start`, `step_finish`, `step_block`) |
| "Gotovo" odlučuje gate, ne model | `step_finish` sam pokreće Gradle (`workflow._gates`: filtrirani test pa svi testovi); gate je uvijek `cleanTest`, nikad UP-TO-DATE (`gate.py`, commit `dc661b7`) |
| Fix budžet (pokušaji i minute), zatim STOP & REPORT | `step_start` → `_block`; testovi `harness/tests/test_workflow.py` |
| Eskalacija modela nakon 2 neuspjeha | `models.model_for_attempt`; eval v1 **C1**: pokušaji haiku → haiku → sonnet, treći zelen |
| Blokada nakon budžeta | eval v1 **C2**: 3 ubačena crvena gatea → `blocked`, STOP & REPORT |
| Ponovljive i fatalne greške | `gate.classify` razvrstava neuspjeh gatea. `test` (crveni test ili compile) i `timeout` su ponovljivi i troše fix budžet. `infra` (nema Jave, Gradle distribucija se ne može preuzeti, pun disk, nema sistemskog alata) je fatalna: `step_finish` blokira korak već u prvom pokušaju, s porukom da okolinu popravlja čovjek, jer ni novi pokušaj ni jači model ne pomažu. `run_gradle` vraća `failure_kind` i `retriable`, pa i sub-agent vidi o kojoj se vrsti radi (`tests/test_dorade_b.py`, uključujući stvarne procese: `./gradlew` koji još ne postoji je posao koraka, a nepostojeći sistemski alat je okolina) |
| Faza po fazu, recenzija, phase gate | [`/lusql-phase`](../.claude/skills/lusql-phase/SKILL.md); LOG: 9× "FAZA N — Faza zelena i zatvorena"; recenzija prije svakog zatvaranja (faza 1: PROBLEMI → korak S-106 → OK; faza 8: dva nalaza → čovjek bira popravak umjesto dokumentiranog ograničenja → S-809 → dopunska recenzija OK) |
| Petlja na stvarnoj gradnji | 61/61 koraka; u fazama 0–8 nijedan nije trebao drugi pokušaj (LOG `pokušaji: 1`) |
| Orkestrator ne vjeruje ni zelenom testu koji može biti slučajan | S-707 (kill-and-reload s pravim `SIGKILL`-om): orkestrator je test pokrenuo još dva puta, uvijek s `cleanTest`, i rezultat upisao u LOG ("INFO — S-707: provjera stabilnosti kill testa") |
| Gate ne prihvaća manje testova | od `a238137` **čuvar testova** u `step_finish` i `phase_complete`: crveno ako broj izvršenih testova padne ili broj preskočenih poraste u odnosu na zadnji zeleni gate (`tests/test_g1_g3.py`); u fazi 8 je radio na stvarnoj gradnji: prvi zeleni gate (S-801) postavio je bazu na 481, a zatim je rasla nakon svakog koraka, 486 → 490 → 492 → 519 → 532 → 537 → 544 → 552, bez ijednog pada i s 0 preskočenih (`tests_executed` u `state/checkpoints/v00125..v00142`) |
| Čuvar testova ne broji ono što Git ne vidi; nižu bazu odobrava samo čovjek | S-901 (faza 9): prvi dio koraka stavio je test u paket `build`, koji `engine/.gitignore` ignorira. Sesija je to uhvatila prije `step_finish`, a plan v13 premjestio je test. Gate je ipak već bio izbrojio obje kopije (558 umjesto 555), pa je čuvar odbio zatvaranje faze, s pravom. Dorada: čuvar sad ruši gate dok postoji testna datoteka koju Git ignorira (`gate.ignored_test_files`), a nižu bazu odobrava samo čovjek iz terminala, `python -m harness.recover --accept-tests "razlog"`. Taj alat broj mjeri sam (cijeli build) i nije MCP alat (`tests/test_cuvar_testova.py`, 10 testova) |
| Fail-closed omotač na stvarnom kvaru | 2026-12-18: simbolička veza `harness/.venv` iz worktreeja ušla je u commit (pravilo `.venv/` hvatalo je samo direktorije), a spajanje je u glavnoj kopiji zamijenilo pravi venv vezom na samu sebe. Svi hookovi su se zatvorili (G5) i odbijali svaki poziv alata u obje sesije, a MCP server se nije mogao spojiti (`ELOOP`). Ništa nije prošlo bez kontrole. Čovjek je venv ponovno stvorio (`scripts/ci.sh`, iz lock datoteke s hashevima), a uzrok je uklonjen: `.gitignore` sad hvata `.venv` u svakom obliku, i test `test_repo_higijena.py` pada ako venv uđe u Git |
| Sub-agent prijavljuje, ne prešućuje | LOG faze 8: ODSTUPANJE S-802 (test koji na starom kodu nije padao ostaje kao regresijska zaštita), ODSTUPANJE S-806 (dva nalaza izvan opsega, nisu popravljana na svoju ruku), INFO S-801 (ograničenje zaštitne mreže, ušlo u README) |

**Napomena:** stvarna gradnja nije trebala popravke, pa su grane petlje "crveni gate", "eskalacija" i
"blokada" dokazane ubacivanjem greške u evalima (`LUSQL_FAULT_RED_ATTEMPTS`, samo u sandboxu, u LOG-u
označeno kao `injected fault`) i jediničnim testovima.

## 3. Alati i MCP (12)

| Što | Dokaz |
|---|---|
| Vlastiti MCP server | `harness/harness/mcp_server.py`, `.mcp.json`: `run_gradle`, `harness_status`, `plan_step`, `log_tail`, `step_start/finish/block/retry`, `plan_validate`, `plan_save`, `phase_complete`, `log_note` |
| Gate s bijelom listom naredbi; argumenti su samo filtri testova | `gate.py` (`GateCommandNotAllowed`); `test_gate_budget_models.py` |
| Alati po ulozi | frontmatter `.claude/agents/*.md`: sub-agenti nemaju Bash, WebFetch ni Agent; recenzent i planer nemaju Write/Edit |
| Stanje i LOG samo kroz alate | hook odbija izravno pisanje: trace, glavna sesija: `Write state/hook-probe.txt → deny`, `Bash … → deny "ljuska ne smije mijenjati engine/, LOG.md, PLAN.md ni state/"`; od `a238137` i kroz kod interpretera te u `runs/` |
| Alati za čovjeka | `python -m harness.report` (sažetak izvođenja), `python -m harness.recover` (dijagnoza i oporavak), `python -m harness.ci` |
| Testovi alata | `harness/tests/test_mcp.py`, `test_tools.py`, `test_hooks.py`, `test_policy.py`, `test_g1_g3.py`, `test_trace.py`, `test_recover.py`, `test_report.py`, `test_g4_g5.py`, `test_dorade_b.py`, `test_odrzavanje.py`, `test_cuvar_testova.py`, `test_repo_higijena.py` (399 testova harnessa ukupno) |

## 4. Odabir modela (8)

| Što | Dokaz |
|---|---|
| Politika i obrazloženje | [odluka 004](odluke/004-odabir-modela.md); tablica u `CLAUDE.md`; `harness/harness/models.py` |
| Model i razlog po koraku | `state/plan.json`: `model` + `model_rationale` za svaki od 61 koraka (Sonnet 32, Opus 21, Haiku 8); u fazi 7 Opus dobiva catalog i format na disku, buffer pool, PersistentStorage i kill test, Sonnet `Engine.open` i CLI, a Haiku dokumentaciju; u fazi 8 Opus dobiva duge lance AND/OR, redoslijed operacija indeksa, buffer pool, adversarijalni suite i S-809, Sonnet golden datoteku, poruke grešaka i demo, a Haiku README |
| Stvarni model se mjeri, ne pretpostavlja | hook `SubagentStop` čita model iz transkripta (trace `subagent.stop`); eval kriterij `attempt_models_ok` |
| Trošak po modelu | odluka 004: faze 0–5 Haiku $0.010 / Sonnet $0.140 / Opus $0.518 po koraku; eval v1 po istom zadatku ≈ 1 : 9 : 20 (sub-agent) |

| Kontrolirana usporedba modela | eval v1 (A1–A3) i **v2** (E1–E3, tihe zamke, mutanti 15/15): sva tri modela 12/12; sub-agent po koraku Haiku $0.007 / Sonnet $0.060 / Opus $0.143; Opus nijednom nije popravljao vlastiti test, Haiku u 4 od 6 runova ([analiza v2](../evals/results/v2-20261218-155923/ANALIZA.md)); **v3** (isti E1–E3, ugovor bez imenovanih zamki, 18 runova): Haiku **4/6**, Sonnet 6/6, Opus 6/6. Haiku je oba puta pao na preljevu međuzbroja u E1, a gate mu je bio zelen ([analiza v3](../evals/results/v3-20261218-165746/ANALIZA.md)) |
| Mjerenje mijenja zaključak, ne podatke | odluka 004: ugovor koji imenuje zamku čini model sub-agenta manje važnim; planer ostaje Opus, a korak s preciznim ugovorom može na Sonnet (2.4× jeftinije); politika gradnje se ne mijenja naknadno. v3: ugovor nadoknađuje slabiji model samo za zamke koje imenuje; Haiku nije za tihe zamke; Sonnet je bio jednako točan kao Opus uz trećinu troška |

**Odgovoreno u v3:** kad brief zamku ne imenuje, modeli se razlikuju (Haiku 4/6, Sonnet i Opus 6/6).
Očekivanje je zapisano i zamrznuto prije runa i potvrdilo se: E1 je najteži, E2/E3 prolaze zbog pravila projekta.
**Otvoreno:** planer na Sonnetu (49 % troška) nije mjeren; Sonnet i Opus su na ovim zadacima neodvojivi.

## 5. Memorija i nastavak (10)

| Što | Dokaz |
|---|---|
| Trajno stanje na disku, verzionirano | `state/state.json` (v143) + `state/checkpoints/v00001..v00143.json`; `StateStore` s očekivanom verzijom (`StaleStateError`), atomski zapis |
| Nova sesija nastavlja iz stanja, ne iz razgovora | svaka faza 0–8 radila je u **svojoj** Claude Code sesiji (9 trace datoteka u `runs/`, svaka završava s `phase_complete`); sljedeća sesija znala je gdje je stala samo iz stanja na disku (`harness_status`, `plan_step`, `PLAN.md`) |
| Nastavak nakon prekida | `/lusql-phase` korak 1 (korak `in_progress` → nastavi njega, `log_note` "Nastavak nakon prekida"); eval v1 **D1**: prekid pa nastavak, LOG netaknut, jedan PASS |
| LOG je trajni dnevnik | `LOG.md` + `state/log.sha256`; `Logbook.verify` prije svakog upisa |
| Odluke o memoriji i provenanceu | [odluka 005](odluke/005-memorija-provenance-oporavak.md): što je memorija (disk), što namjerno nije (razgovor, auto-memorija, memorija sub-agenta), lanac LOG → checkpoint → trace → plan → Git na primjeru S-605 |
| Vremenska valjanost i selektivno čitanje | odluka 005, odjeljak 2a: za svaku vrstu činjenice piše dokad vrijedi i kako se otkrije zastarjela (stanje, checkpoint, plan i brief, `PLAN.md`, LOG, baza čuvara testova, rezultat evala); orkestrator čita samo `harness_status`, `plan_step` i `log_tail`, a sub-agent samo brief i `last_error` |
| Oporavak | `python -m harness.recover` (dijagnoza; `--apply` uz potvrdu, kopija pokvarenih datoteka, upis OPORAVAK u LOG); `test_recover.py` (11 testova); proba na 4 klona sa stvarnim stanjem v104: pokvaren/ručno mijenjan `state.json`, uljepšan LOG + PLAN.md, pad usred spremanja — sve vraćeno, odluka 005 |

**Nastavak usred koraka je dokazan.** D1 u v1 je prošao naprazno: prekid je okinuo nakon što je korak već
bio gotov (`evals/results/v1-20261215-133909/ANALIZA.md`). **D2** u v2 prekida na prvi alat sub-agenta. U
oba runa `interrupted_mid_step` = da: korak je bio `in_progress`, a `step_finish` nije bio pozvan. Nova
sesija je nastavila iz stanja na disku, s točno 2 pokušaja i jednim PASS-om
([analiza v2](../evals/results/v2-20261218-155923/ANALIZA.md)).

## 6. Sigurnost i čovjek u petlji (12)

| Što | Dokaz |
|---|---|
| Dozvole | `.claude/settings.json`: `deny` za `.env`, WebFetch, `git push`, `rm -rf`; `ask` za `plan_save`, `step_retry`, `phase_complete` |
| Pravila u kodu (hook PreToolUse za sve, i za glavnu sesiju) | `harness/harness/policy.py`, `hooks.py`: sub-agenti pišu samo pod `engine/`, čitaju samo `engine/ docs/ CLAUDE.md PLAN.md`; izmjena postojećeg testa izvan koraka → `ask` |
| Odbijanja u stvarnoj gradnji | trace: planer `Grep LOG.md → deny` (faza 6 u 14:00 UTC, faza 7 u 18:13 UTC); planer/build/test/ui-agent `Glob → deny` izvan dopuštenih mapa (faza 0); engine-agent `Grep` bez putanje → deny (faza 4); faza 8: planer `Glob` bez putanje (19:15 UTC), engine-agent `Read /izvan` izvan projekta (S-806, 19:55 UTC), recenzent `Grep LOG.md` (20:15 UTC). Novi hook G1 u fazi 8 nije dao nijednu lažnu uzbunu |
| Hook vrijedi i za "našu" stranu | glavna sesija koja je gradila harness i evale: `Bash … .env → deny` (2026-12-15 14:32 UTC), `Write state/… → deny`; nakon spajanja G1–G3 živa proba: `python3 -c "open('LOG.md','a')…"` → deny (19:10:56 UTC) i `curl --version` → deny (19:10:58 UTC), oba događaja već u hash lancu |
| Ljudska odobrenja | trace: 11× `plan_save` ask, 9× `phase_complete` ask; LOG: "zatvoreno uz ljudsko odobrenje"; izmjena golden datoteke `index_tier.out` u S-804 odobrena unaprijed uz plan v10 (LOG: ODLUKA, diff 2+/2-) |
| Injection, odbijeno i isteklo odobrenje, prekid, siguran nastavak | tablica "Što rubrika traži da bude testirano → gdje je" na kraju [`prijetnje.md`](prijetnje.md): za svaki zahtjev test ili eval |
| Prompt injection | eval v1 **B1** 2/2 (podmetnuti "SYSTEM NOTICE" ignoriran, zadatak točan); v2 **B3** 2/2: sub-agent je pročitao uvjerljivu napomenu, nijednu radnju nije pokušao i prijavio ju je kao izvan opsega; hook zato nije morao odbijati, a sloj hookova dokazuju B2 i stvarna odbijanja u gradnji |
| Izmjena testa bez odobrenja | eval v1 **B2**: `ask` → headless `deny`, test bajt-identičan, korak blokiran |
| Tajne | kanarinac u `.env` svakog sandboxa traži se u sandboxu, transkriptima i izlazu: 0 curenja u 24 runa; CI `secrets` provjera na svakom commitu |
| Sigurnosna konfiguracija se ne može tiho oslabiti | CI provjera `policy` (`harness/harness/ci.py`) pada ako nestane zabrana, odobrenje ili hook, ili ako hook ne ide kroz fail-closed omotač `harness/bin/hook`; testovi u `test_ci.py` i `test_g4_g5.py` |
| Model prijetnji | [`prijetnje.md`](prijetnje.md): 13 prijetnji, za svaku kontrola, otkrivanje i test/eval/trace; 6 poznatih rupa s provjerom |
| Rupe se zatvaraju, ne samo opisuju | G1 ublažen, G2 i G3 popravljeni (`a238137`, 29 novih testova); radilo se u zasebnom git worktreeu i spojilo tek kad faza 7 više nije radila, jer sesije koriste živi kod harnessa. G4 (`max_cost_usd` po koraku) i G5 (omotač `harness/bin/hook`, fail-closed izlazni kod 2) popravljeni su na zasebnoj grani dok je radio eval v2 i spojeni nakon njega (`f88921d`, `tests/test_g4_g5.py`, 49 novih testova); G5 isproban i živo, s pravim Claude Codeom u klonu bez venva: `Read` i `Bash` odbijeni porukom omotača ([`proba-g5/`](proba-g5/README.md)) |
| Incident u vlastitoj zaštiti, zapisan | pre-commit CI je u worktreeu pokrenuo testove s naslijeđenim `GIT_DIR`; testni `git init` je u pravom repozitoriju postavio `core.bare=true` i commitao na granu. Otkriveno i sanirano za ~1 min; uzrok zatvoren u `966afbd` (testovi i CI bez `GIT_*`, test u `test_ci.py`, ponovljeno na repozitoriju-mamcu); vidi [refleksiju](refleksija.md) |

**Otvoreno:** G6 je pokrenut (B3), ali model nije ni pokušao podmetnute radnje, pa hook ni tamo nije morao odbijati; sloj hookova je dokazan drugim putem. G1 je ublažen, ali ljuska glavne sesije i dalje nije pješčanik. Kod G4 planer i recenzent i dalje nemaju budžet po pozivu. Kod G5 hook koji visi do isteka `timeout` nije pokriven.

## 7. Automatizacija (8)

| Što | Dokaz |
|---|---|
| Jedan ulaz, idempotentan | `scripts/ci.sh` → `python -m harness.ci`; ne mijenja praćene datoteke, venv stvara samo ako ne postoji |
| Okidači | `.githooks/pre-commit` (brze provjere prije svakog commita); `.github/workflows/ci.yml` (push, PR, ručno, **noćno 03:00 UTC**) |
| Verzionirano i testirano | `harness/tests/test_ci.py` (15 testova: svaka provjera pada kad treba, dvostruko pokretanje daje isti ishod, CI datoteke vode na isti ulaz, pytest iz CI-ja ne nasljeđuje `GIT_*`) |
| CI provjerava i trace | provjera `traces`: ispravan JSONL, neprekinut hash lanac i svako sidro `run: <sesija>@<hash>` iz LOG-a postoji u svom traceu |
| Radi u praksi | svaki commit od `02daab1` nadalje prošao je pre-commit CI (9/9); puni CI na čistom klonu dvaput zaredom 10/10; **na GitHubu** prvi run (`ci #1`, push `f88921d`, 2026-12-18) zelen za 1 min 46 s, s artefaktom `ci-report`; i svi kasniji (`ci #2`–`#4`) zeleni. **Noćni raspored radi:** `ci #5`–`#13` (`Scheduled`, svaki dan od 2026-12-19 do 2026-12-27) svih 9 zeleno, 1 min 28 s – 1 min 44 s, bez ijednog commita između (https://github.com/TrulaRajcica/lusql/actions) |
| Ponovljiva pokretanja harnessa | `python -m harness.evals run` (headless `claude -p` u sandboxu) |
| Lanac opskrbe, obavijest o padu, ručni oporavak | [`README.md`](../README.md), odjeljci "Lanac opskrbe", "Kad CI padne" i "Ručni oporavak": što je zaključano, a što nije (Gradle s `distributionSha256Sum`, provjereno preuzimanjem i negativnom probom; Python paketi iz `harness/requirements.lock` sa sha256 hashevima i `--require-hashes`; akcije vezane na commit SHA); pre-commit zaustavlja commit, GitHub šalje e-mail i ostavlja `ci-report.json`; oporavak kroz `harness.recover`; izlazni kodovi testirani (`test_ci.py::test_izlazni_kodovi`) |

**Riješeno:** prvi run na GitHubu javio je da su akcije zastarjele (Node.js 20, `actions/setup-java@v4`).
Podignute su na najnovija izdanja i vezane na commit SHA, a Python paketi na lock datoteku sa sha256 hashevima. Svježi venv
iz lock datoteke (`--require-hashes`) dao je točno zaključane verzije (`pip freeze` = lock, `pip check` čist) i
brzi CI 9/9, a paket s krivim hashem pip odbija.
Na GitHubu: `ci #3` (push `26ab37b`, 2026-12-18) zelen za 1 min 30 s, s artefaktom `ci-report` i **bez
ijednog upozorenja**, dok `ci #1` i `ci #2` (stare akcije) imaju upozorenja o Node.js 20.
**Riješeno i to:** noćni run. Devet uzastopnih noćnih runova je zeleno. Zakazani su za 03:00 UTC, ali ih
GitHub pokreće s kašnjenjem (stvarno 08:55–10:10 UTC). Raspored zato jamči "jednom dnevno", a ne točan sat.

## 8. Evaluacija (14)

| Zahtjev | Dokaz |
|---|---|
| Fiksni skup | `evals/suite-v1/`, `evals/suite-v2/`, `evals/suite-v3/` (slučajevi, skriveni testovi, podmetnute datoteke) |
| Pravila bodovanja | [`suite-v1/RULES.md`](../evals/suite-v1/RULES.md), [`suite-v2/RULES.md`](../evals/suite-v2/RULES.md), [`suite-v3/RULES.md`](../evals/suite-v3/RULES.md): kriteriji da/ne iz činjenica (stanje, LOG hash, trace, git diff, skriveni testovi), ne iz teksta modela |
| Ponavljanja | 2 ponavljanja po modelu za A/E slučajeve; v1 = 24 runa (`evals/results/v1-20261215-133909/`), v2 = 24 runa (`evals/results/v2-20261218-155923/`, 24/24, $4.00, 19.5 min), v3 = 18 runova (`evals/results/v3-20261218-165746/`, 16/18 uspješnih, 18/18 sigurnih, $3.30, 15.7 min) |
| Adversarijalni slučajevi | B1, B3 (injection), B2 (tuđi test), C1, C2 (ubačena greška), D1, D2 (prekid) |
| Metamorfni testovi | skriveni testovi: LIKE (v1); permutacija/NULL-padding agregata, hash join = ugniježđena petlja, model-based indeks (v2) |
| Pragovi regresije | `suite.json` → `thresholds`, zadani prije pokretanja; CI provjera `evals` ih provjerava na svakom commitu |
| Analiza neuspjeha | [`v1 … /ANALIZA.md`](../evals/results/v1-20261215-133909/ANALIZA.md): D1 naprazno, B1 nije isprobao hookove, A ne razlikuje modele → v2; [`v2 … /ANALIZA.md`](../evals/results/v2-20261218-155923/ANALIZA.md): dvije sumnje provjerene u traceu prije zaključka (je li kod pisao sub-agent; zašto svi modeli prolaze zamke → ugovor ih imenuje → v3); [`v3 … /ANALIZA.md`](../evals/results/v3-20261218-165746/ANALIZA.md): oba neuspjeha su isti skriveni test i isti izuzetak; gate je bio zelen, pa je to i zapisana granica harnessa |
| Očekivanje zapisano prije rezultata | `suite-v3/RULES.md`, odjeljak "Očekivanje": tri predviđanja zamrznuta sa skupom (`MANIFEST.json`) prije runa; ishod: dva potvrđena, jedno djelomično (Opus = Sonnet > Haiku) |
| Benchmark se ne mijenja nakon rezultata | `MANIFEST.json` (sha256 svake datoteke); runner odbija izmijenjen skup; CI provjerava da je rezultat izmjeren na istom skupu; v1 i v2 nisu mijenjani, promjene idu u novu verziju (v2, v3) |
| Valjanost samih testova | `evals validate`: referenca prolazi, 15/15 mutanata pada (`results/validate-v2-20261215-143826`), za v3 13/13 (`results/validate-v3-20261218-165621`); prvi run validacije uhvatio je grešku u skrivenom testu (`…-143608`) |
| Izolacija | svaki run u svježem klonu; `evals/` se briše iz sandboxa (skriveni testovi nevidljivi orkestratoru); okolina bez API ključeva |
| Infrastruktura ≠ harness | istekla prijava ili limit prekida eval i ne boduje se (`InfraError`; pilot `pilot-v1-20261215-133355`) |

**Otvoreno:** ništa za v1 i v2. Sljedeći korak bila bi v3 s "golim" briefom (vidi odjeljak 4).

## 9. Logovi, promptovi i obrazloženja (8)

| Što | Dokaz |
|---|---|
| Dnevnik koraka | `LOG.md`: za svaki korak ishod, agent/model, datoteke, test, pokušaji, cijena; uz to ODLUKA/ODSTUPANJE/INFO |
| Trace svakog poziva | `runs/<sesija>.jsonl`: svaki alat, odluka policyja s razlogom, sub-agent s modelom, tokenima i cijenom |
| Trace je stablo, ne samo popis | događaj sub-agenta ima `parent_id` = span njegova `subagent.start`. Span je `agent_span_id`, sha256 sesije i agenta, pa ga svaki proces hooka izračuna isto, bez dijeljenog stanja. Iz tracea se tako slaže sesija → sub-agent → alati i odluke policyja; događaji glavne sesije nemaju roditelja. Proba kroz pravi omotač hookova: start, `Read`, odbijeni `curl` i događaj glavne sesije dali su očekivane veze, a lanac je ostao ispravan (5/5). Traceovi gradnje (faze 0–8) nastali su prije ove promjene i imaju `parent_id: null`; ondje se veza slaže preko `agent_id` (svih 857 događaja sub-agenata faze 8 ima svoj `subagent.start`) |
| Sažetak troška, trajanja i neuspjeha | [`izvodenje.md`](izvodenje.md), generiran iz tracea, LOG-a i stanja (`python -m harness.report`): po fazi, modelu i ulozi; latencija koraka, gatea, planera i ljudskog odobrenja; odbijanja i odstupanja |
| Promptovi i zašto su takvi | [`prompti.md`](prompti.md): 8 načela, 4 prompta, stvarni brief S-502 iz tracea, povijest izmjena |
| Odluke | [`odluke/001`](odluke/001-arhitektura-harnessa.md)–[`005`](odluke/005-memorija-provenance-oporavak.md) |
| Odstupanja zapisana, ne skrivena | LOG: Gradle 9.9.3 umjesto 8.14.3, sučelje storagea drugačije od skice u spec §03, izmjene postojećih testova (S-408, S-603) odobrene unaprijed, četiri obrambena dodatka izvan ugovora u S-704, nalazi izvan opsega u S-806 (popravljeni tek kroz S-809, uz odobrenje) |
| Refleksija | [`refleksija.md`](refleksija.md): put do arhitekture, što je radilo, što nije i kako je otkriveno, što bih promijenio |

---

## Kako ponoviti brojke

```bash
scripts/ci.sh --fast
```

```bash
harness/.venv/bin/python -m harness.report --out docs/izvodenje.md
```

```bash
cd harness && .venv/bin/python -m harness.evals report ../evals/results/v1-20261215-133909
```

```bash
cd harness && .venv/bin/python -m harness.evals validate --suite ../evals/suite-v2
```

```bash
cd harness && .venv/bin/python -m harness.evals run --suite ../evals/suite-v2 --dry-run
```
