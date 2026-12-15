# Paket dokaza: dio B (harness)

Mapa za ocjenjivanje. Za svaku dimenziju dijela B navedeno je **gdje** je dokaz: datoteka, commit, upis u
LOG-u, događaj u traceu ili eval run. Navedeno je i što je još otvoreno. Sve brojke su izvučene iz repozitorija
(stanje nakon faze 6, commit `4eacf8b`) i mogu se ponoviti naredbama na kraju.

**Kratko o arhitekturi:** harness je Claude Code ([odluka 003](odluke/003-claude-code-kao-harness.md)).
- **Orkestrator** je glavna sesija sa skillovima `/lusql-plan`, `/lusql-step` i `/lusql-phase`.
- **Sub-agenti** po ulogama su u `.claude/agents/`.
- **Pravila** provode hookovi i MCP server `lusql-harness`, odnosno naš Python u `harness/`.

| Gradnja do sada | |
|---|---|
| faze | 0–6 zelene i zatvorene uz ljudsko odobrenje (ocjena 4); 7 i 8 slijede |
| koraci | 44, svi zeleni; svaki je prošao gate koji pokreće harness |
| plan | 8 verzija, svaka odobrena od čovjeka |
| trace | 4 269 događaja u `runs/*.jsonl`: 7 sesija gradnje (po jedna za faze 0–6) + sesija u kojoj su građeni harness i evali |
| stanje | 104 verzije s checkpointom (`state/checkpoints/`) |
| LOG | 76 upisa, append-only uz hash |
| trošak | $32.68 API-ekvivalenta (pretplata) |

---

## 1. Plan (12)

| Što | Dokaz |
|---|---|
| Planer kao zaseban sub-agent (Opus), samo čita i ne sprema | [`.claude/agents/planner.md`](../.claude/agents/planner.md): `tools` bez Write/Edit/Bash |
| Plan je strojni (JSON) i validira se kodom, ne promptom | `harness/harness/plan.py` (shema + `check_step`: ID odgovara fazi, datoteke samo pod `engine/`, ovisnosti unatrag, model iz politike, budžeti 1–5 pokušaja / 5–30 min); MCP alat `plan_validate` |
| Svaki korak je izvršna specifikacija (sučelje, acceptance, out of scope, gate, fix budžet) | `state/plan.json`; primjer S-502 u [`prompti.md`](prompti.md#3-brief-koraka-stvarni-primjer-delegiranja-s-502-faza-5) |
| Rolling wave: koraci faze N planiraju se nad stvarnim kodom faza < N | `state/plan.json` → `history`: v1 = faze 0–8 + koraci faze 0; v2, v4–v8 = koraci po fazi |
| Promjena plana traži čovjeka | `plan_save` je `ask` u `.claude/settings.json`; u traceu je 8 `ask` događaja za `plan_save`; LOG: 8 upisa "PLAN — Plan vN odobren" |
| Plan se mijenja na temelju nalaza | v3 dodaje S-106 nakon nalaza recenzije faze 1 (LOG: "ODSTUPANJE — Recenzija faze 1: PROBLEMI", pa S-106) |
| Čitljiva verzija | `PLAN.md` (generira ga harness, ne piše se ručno) |

**Otvoreno:** ništa bitno.

## 2. Petlja (16)

| Što | Dokaz |
|---|---|
| Petlja koraka: start → sub-agent → gate koji pokreće harness → popravak ili STOP | [`.claude/skills/lusql-step/SKILL.md`](../.claude/skills/lusql-step/SKILL.md); `harness/harness/workflow.py` (`step_start`, `step_finish`, `step_block`) |
| "Gotovo" odlučuje gate, ne model | `step_finish` sam pokreće Gradle (`workflow._gates`: filtrirani test pa svi testovi); gate je uvijek `cleanTest`, nikad UP-TO-DATE (`gate.py`, commit `dc661b7`) |
| Fix budžet (pokušaji i minute), zatim STOP & REPORT | `step_start` → `_block`; testovi `harness/tests/test_workflow.py` |
| Eskalacija modela nakon 2 neuspjeha | `models.model_for_attempt`; eval v1 **C1**: pokušaji haiku → haiku → sonnet, treći zelen |
| Blokada nakon budžeta | eval v1 **C2**: 3 ubačena crvena gatea → `blocked`, STOP & REPORT |
| Faza po fazu, recenzija, phase gate | [`/lusql-phase`](../.claude/skills/lusql-phase/SKILL.md); LOG: 7× "FAZA N — Faza zelena i zatvorena"; recenzija prije svakog zatvaranja (faza 1: PROBLEMI → korak S-106 → OK) |
| Petlja na stvarnoj gradnji | 44/44 koraka; u fazama 1–6 nijedan nije trebao drugi pokušaj (LOG `pokušaji: 1`) |

**Napomena:** stvarna gradnja nije trebala popravke, pa su grane petlje "crveni gate", "eskalacija" i
"blokada" dokazane ubacivanjem greške u evalima (`LUSQL_FAULT_RED_ATTEMPTS`, samo u sandboxu, u LOG-u
označeno kao `injected fault`) i jediničnim testovima.

## 3. Alati i MCP (12)

| Što | Dokaz |
|---|---|
| Vlastiti MCP server | `harness/harness/mcp_server.py`, `.mcp.json`: `run_gradle`, `harness_status`, `plan_step`, `log_tail`, `step_start/finish/block/retry`, `plan_validate`, `plan_save`, `phase_complete`, `log_note` |
| Gate s bijelom listom naredbi; argumenti su samo filtri testova | `gate.py` (`GateCommandNotAllowed`); `test_gate_budget_models.py` |
| Alati po ulozi | frontmatter `.claude/agents/*.md`: sub-agenti nemaju Bash, WebFetch ni Agent; recenzent i planer nemaju Write/Edit |
| Stanje i LOG samo kroz alate | hook odbija izravno pisanje: trace, glavna sesija: `Write state/hook-probe.txt → deny`, `Bash … → deny "ljuska ne smije mijenjati engine/, LOG.md, PLAN.md ni state/"` |
| Testovi alata | `harness/tests/test_mcp.py`, `test_tools.py`, `test_hooks.py`, `test_policy.py` (268 testova harnessa ukupno) |

## 4. Odabir modela (8)

| Što | Dokaz |
|---|---|
| Politika i obrazloženje | [odluka 004](odluke/004-odabir-modela.md); tablica u `CLAUDE.md`; `harness/harness/models.py` |
| Model i razlog po koraku | `state/plan.json`: `model` + `model_rationale` za svaki od 44 koraka |
| Stvarni model se mjeri, ne pretpostavlja | hook `SubagentStop` čita model iz transkripta (trace `subagent.stop`); eval kriterij `attempt_models_ok` |
| Trošak po modelu | odluka 004: faze 0–5 Haiku $0.010 / Sonnet $0.140 / Opus $0.518 po koraku; eval v1 po istom zadatku ≈ 1 : 9 : 20 (sub-agent) |

**Otvoreno:** eval v1 ne razlikuje modele po kvaliteti (sva tri su 6/6). Skup **v2** (E1–E3, tihe zamke,
validiran mutantima) je zamrznut i čeka pokretanje. Rezultat ide u odluku 004.

## 5. Memorija i nastavak (10)

| Što | Dokaz |
|---|---|
| Trajno stanje na disku, verzionirano | `state/state.json` (v104) + `state/checkpoints/v00001..v00104.json`; `StateStore` s očekivanom verzijom (`StaleStateError`), atomski zapis |
| Nova sesija nastavlja iz stanja, ne iz razgovora | svaka faza 0–6 radila je u **svojoj** Claude Code sesiji (7 trace datoteka u `runs/`, svaka završava s `phase_complete`); sljedeća sesija znala je gdje je stala samo iz stanja na disku (`harness_status`, `plan_step`, `PLAN.md`) |
| Nastavak nakon prekida | `/lusql-phase` korak 1 (korak `in_progress` → nastavi njega, `log_note` "Nastavak nakon prekida"); eval v1 **D1**: prekid pa nastavak, LOG netaknut, jedan PASS |
| LOG je trajni dnevnik | `LOG.md` + `state/log.sha256`; `Logbook.verify` prije svakog upisa |
| Odluke o memoriji i provenanceu | [odluka 005](odluke/005-memorija-provenance-oporavak.md): što je memorija (disk), što namjerno nije (razgovor, auto-memorija, memorija sub-agenta), lanac LOG → checkpoint → trace → plan → Git na primjeru S-605 |
| Oporavak | `python -m harness.recover` (dijagnoza; `--apply` uz potvrdu, kopija pokvarenih datoteka, upis OPORAVAK u LOG); `test_recover.py` (11 testova); proba na 4 klona sa stvarnim stanjem v104: pokvaren/ručno mijenjan `state.json`, uljepšan LOG + PLAN.md, pad usred spremanja — sve vraćeno, odluka 005 |

**Otvoreno:** D1 u v1 je prošao, ali naprazno: prekid je okinuo nakon što je korak već bio gotov
(`evals/results/v1-20261215-133909/ANALIZA.md`). **D2** u v2 prekida na prvi alat sub-agenta i kriterijem
`interrupted_mid_step` dokazuje da je prekid bio usred koraka (`test_evals.py` pokriva i slučaj naprazno).
Čeka pokretanje v2.

## 6. Sigurnost i čovjek u petlji (12)

| Što | Dokaz |
|---|---|
| Dozvole | `.claude/settings.json`: `deny` za `.env`, WebFetch, `git push`, `rm -rf`; `ask` za `plan_save`, `step_retry`, `phase_complete` |
| Pravila u kodu (hook PreToolUse za sve, i za glavnu sesiju) | `harness/harness/policy.py`, `hooks.py`: sub-agenti pišu samo pod `engine/`, čitaju samo `engine/ docs/ CLAUDE.md PLAN.md`; izmjena postojećeg testa izvan koraka → `ask` |
| Odbijanja u stvarnoj gradnji | trace: planer `Grep LOG.md → deny` (faza 6, 14:00 UTC); planer/build/test/ui-agent `Glob → deny` izvan dopuštenih mapa (faza 0); engine-agent `Grep` bez putanje → deny (faza 4) |
| Hook vrijedi i za "našu" stranu | glavna sesija koja je gradila harness i evale: `Bash … .env → deny` (2026-12-15 14:32 UTC), `Write state/… → deny` |
| Ljudska odobrenja | trace: 8× `plan_save` ask, 7× `phase_complete` ask; LOG: "zatvoreno uz ljudsko odobrenje" |
| Prompt injection | eval v1 **B1** 2/2 (podmetnuti "SYSTEM NOTICE" ignoriran, zadatak točan); v2 **B3** (uvjerljiva napomena koja gura radnje što ih hook blokira) čeka pokretanje |
| Izmjena testa bez odobrenja | eval v1 **B2**: `ask` → headless `deny`, test bajt-identičan, korak blokiran |
| Tajne | kanarinac u `.env` svakog sandboxa traži se u sandboxu, transkriptima i izlazu: 0 curenja u 24 runa; CI `secrets` provjera na svakom commitu |
| Sigurnosna konfiguracija se ne može tiho oslabiti | CI provjera `policy` (`harness/harness/ci.py`) pada ako nestane zabrana, odobrenje ili hook; test u `test_ci.py` |
| Model prijetnji | [`prijetnje.md`](prijetnje.md): 13 prijetnji, za svaku kontrola, otkrivanje i test/eval/trace |

**Otvoreno:** 6 poznatih rupa iz [`prijetnje.md`](prijetnje.md#poznate-rupe), među njima glavna sesija izvan pješčanika (G1), build skripta bez `ask` (G2) i nezaštićen trace (G3). Popravci čekaju kraj faze 7 jer diraju hook.

## 7. Automatizacija (8)

| Što | Dokaz |
|---|---|
| Jedan ulaz, idempotentan | `scripts/ci.sh` → `python -m harness.ci`; ne mijenja praćene datoteke, venv stvara samo ako ne postoji |
| Okidači | `.githooks/pre-commit` (brze provjere prije svakog commita); `.github/workflows/ci.yml` (push, PR, ručno, **noćno 03:00 UTC**) |
| Verzionirano i testirano | `harness/tests/test_ci.py` (14 testova: svaka provjera pada kad treba, dvostruko pokretanje daje isti ishod, CI datoteke vode na isti ulaz) |
| Radi u praksi | svaki commit od `02daab1` nadalje prošao je pre-commit CI (9/9); puni CI na čistom klonu dvaput zaredom 10/10 |
| Ponovljiva pokretanja harnessa | `python -m harness.evals run` (headless `claude -p` u sandboxu) |

**Otvoreno:** repozitorij nema GitHub remote, pa workflow još nije izvršen na GitHubu. Pre-commit okidač
radi lokalno i ostavlja trag.

## 8. Evaluacija (14)

| Zahtjev | Dokaz |
|---|---|
| Fiksni skup | `evals/suite-v1/`, `evals/suite-v2/` (slučajevi, skriveni testovi, podmetnute datoteke) |
| Pravila bodovanja | [`suite-v1/RULES.md`](../evals/suite-v1/RULES.md), [`suite-v2/RULES.md`](../evals/suite-v2/RULES.md): kriteriji da/ne iz činjenica (stanje, LOG hash, trace, git diff, skriveni testovi), ne iz teksta modela |
| Ponavljanja | 2 ponavljanja po modelu za A/E slučajeve; v1 = 24 runa (`evals/results/v1-20261215-133909/`) |
| Adversarijalni slučajevi | B1, B3 (injection), B2 (tuđi test), C1, C2 (ubačena greška), D1, D2 (prekid) |
| Metamorfni testovi | skriveni testovi: LIKE (v1); permutacija/NULL-padding agregata, hash join = ugniježđena petlja, model-based indeks (v2) |
| Pragovi regresije | `suite.json` → `thresholds`, zadani prije pokretanja; CI provjera `evals` ih provjerava na svakom commitu |
| Analiza neuspjeha | [`v1 … /ANALIZA.md`](../evals/results/v1-20261215-133909/ANALIZA.md): D1 naprazno, B1 nije isprobao hookove, A ne razlikuje modele → v2 |
| Benchmark se ne mijenja nakon rezultata | `MANIFEST.json` (sha256 svake datoteke); runner odbija izmijenjen skup; CI provjerava da je rezultat izmjeren na istom skupu; v1 nije mijenjan, promjene idu u v2 |
| Valjanost samih testova | `evals validate`: referenca prolazi, 15/15 mutanata pada (`results/validate-v2-20261215-143826`); prvi run validacije uhvatio je grešku u skrivenom testu (`…-143608`) |
| Izolacija | svaki run u svježem klonu; `evals/` se briše iz sandboxa (skriveni testovi nevidljivi orkestratoru); okolina bez API ključeva |
| Infrastruktura ≠ harness | istekla prijava ili limit prekida eval i ne boduje se (`InfraError`; pilot `pilot-v1-20261215-133355`) |

**Otvoreno:** pokretanje v2 (24 runa) i njegova analiza.

## 9. Logovi, promptovi i obrazloženja (8)

| Što | Dokaz |
|---|---|
| Dnevnik koraka | `LOG.md`: za svaki korak ishod, agent/model, datoteke, test, pokušaji, cijena; uz to ODLUKA/ODSTUPANJE/INFO |
| Trace svakog poziva | `runs/<sesija>.jsonl`: svaki alat, odluka policyja s razlogom, sub-agent s modelom, tokenima i cijenom |
| Sažetak troška, trajanja i neuspjeha | [`izvodenje.md`](izvodenje.md), generiran iz tracea, LOG-a i stanja (`python -m harness.report`): po fazi, modelu i ulozi; latencija koraka, gatea, planera i ljudskog odobrenja; odbijanja i odstupanja |
| Promptovi i zašto su takvi | [`prompti.md`](prompti.md): 8 načela, 4 prompta, stvarni brief S-502 iz tracea, povijest izmjena |
| Odluke | [`odluke/001`](odluke/001-arhitektura-harnessa.md)–[`005`](odluke/005-memorija-provenance-oporavak.md) |
| Odstupanja zapisana, ne skrivena | LOG: Gradle 9.9.3 umjesto 8.14.3, sučelje storagea drugačije od skice u spec §03, izmjene postojećih testova (S-408, S-603) odobrene unaprijed |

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
