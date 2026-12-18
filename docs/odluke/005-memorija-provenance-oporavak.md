# 005 — Trajna memorija, provenance i oporavak

- **Datum:** 2026-12-15
- **Status:** prihvaćeno. Memorija na disku radi od faze 0; alat za oporavak (`harness.recover`) dodan je nakon faze 6.
- **Povezano:** [001](001-arhitektura-harnessa.md), [003](003-claude-code-kao-harness.md), `harness/harness/state.py`,
  `logbook.py`, `plan.py`, `workflow.py`, `recover.py`, [model prijetnji](../prijetnje.md) T6

## Kontekst

Gradnja traje kroz mnogo sesija: svaka faza ima svoju, a sesija može pasti usred koraka. Claude Code ima i
vlastitu memoriju: kontekst razgovora koji se sažima kad naraste, `CLAUDE.md` i auto-memoriju korisnika.
Moramo odlučiti tri stvari:
- iz čega nova sesija zna gdje je gradnja stala;
- kako se za svaku tvrdnju (korak gotov, trošak, odobrenje) može pokazati odakle dolazi;
- što radimo kad se ta memorija pokvari.

## Odluka

### 1. Izvor istine je disk, a razgovor nije memorija

| Datoteka | Što drži | Tko piše | Zaštita | Provenance |
|---|---|---|---|---|
| `state/state.json` | faza i njen status, korak u tijeku, za svaki korak status, pokušaje, model, zadnju grešku i početak; ukupni trošak | samo `Workflow` kroz MCP alate | atomski zapis (tmp + `os.replace`); očekivana verzija (`StaleStateError`); hook odbija izravno pisanje | `version`, `updated_at`, `updated_by`, `reason` u svakoj verziji |
| `state/checkpoints/vNNNNN.json` | kopija svake verzije stanja (104 nakon faze 6, 143 nakon faze 8) | `StateStore.save`, odmah nakon `state.json` | zapisuje se jednom i nikad ne mijenja | isto kao stanje; niz verzija je povijest |
| `state/plan.json` | faze i koraci kao izvršna specifikacija | `plan_save`, samo uz ljudsko odobrenje | shema i `check_steps`; `ask` u postavkama i u hooku | `history`: verzija, tko je odobrio, što se promijenilo, model, vrijeme |
| `PLAN.md` | čitljiv prikaz plana i stanja | generira se nakon svakog spremanja | nije izvor, uvijek se može ponovno generirati | — |
| `LOG.md` + `state/log.sha256` | dnevnik koraka, odluka i odstupanja | `Logbook.append`, samo kroz MCP alate | samo dodavanje; hash se provjerava prije svakog upisa i u CI-ju | po upisu: ishod, agent/model, datoteke, test, pokušaji, cijena, `run` (sesija) |
| `runs/<sesija>.jsonl` | svaki poziv alata, odluka policyja, sub-agent s tokenima i cijenom | hookovi, automatski | hash lanac (`prev` u svakom događaju, zaključavanje datoteke); sidro u LOG-u (`run: <sesija>@<hash>`); CI provjera; hook odbija izravno pisanje | `run_id`, `agent_id/type`, `step_id`, `attempt`, `ts` |
| Git | sve gore navedeno, nakon svake faze | čovjek, uz pregled | povijest commitova | autor, poruka, diff |

**Namjerno nije memorija:**
- **Kontekst razgovora.** Sažimanje gubi detalje, a nova sesija ga ne vidi. Skill `/lusql-phase` zato uvijek
  počinje od `harness_status`, a ne od onoga što "pamti".
- **Auto-memorija Claude Codea i korisnička memorija.** Nisu u repozitoriju i čovjek ih ne pregledava.
  Zamjenski backend ih isključuje (`claude_code.py`), a eval sandbox briše varijable okoline `CLAUDE_CODE_*`.
- **Memorija sub-agenta.** Sub-agent dobiva samo brief koraka i čita samo `engine/ docs/ CLAUDE.md PLAN.md`
  (policy). Između pokušaja prenosi se jedino `last_error` iz stanja, a on ide u brief sljedećeg pokušaja.

### 2. Provenance: od tvrdnje do dokaza

Svaka tvrdnja u LOG-u može se pratiti do sirovog događaja. Primjer je S-605 iz faze 6:

1. **LOG** (`## S-605 … 14:42 UTC`): PASS, `engine-agent / claude-opus-5-5`, 1 pokušaj, $1.4913,
   `run: 2ddc3af7-…`.
2. **Stanje:** checkpoint v92 (`reason: "S-605 pokušaj 1"`, 14:37:38, `in_progress`) → v93 (`"S-605 gotov"`,
   14:42:12, `done`).
3. **Trace** `runs/2ddc3af7-….jsonl`: `subagent.stop` u 14:42:04, `engine-agent`, Opus, `attempt: 1`,
   24 turna, $1.491306. Iz tog zbroja `step_finish` računa cijenu upisanu u LOG.
4. **Plan** `history` v8: koraci faze 6 odobreni u 14:28:33. Taj je plan dodijelio Opus i budžet koraku S-605.
5. **Git:** commit `4eacf8b` sadrži sve navedeno zajedno s kodom koraka.

### 2a. Vremenska valjanost: što vrijedi sada, a što je vrijedilo tada

Svaka činjenica u memoriji ima vrijeme i verziju. Nova činjenica staru ne briše, nego je pretvara u
povijest. Zato se uvijek može reći i što vrijedi sada i što je vrijedilo u nekom trenutku.

| Činjenica | Vrijedi | Kad prestaje vrijediti | Kako se otkrije zastarjela |
|---|---|---|---|
| stanje (`state.json`) | samo najnovija verzija | čim netko spremi novu | spremanje s očekivanom starijom verzijom se odbija (`StaleStateError`, `test_zastarjelo_stanje_se_odbija`) |
| checkpoint `vNNNNN` | zauvijek, kao snimka trenutka `updated_at` | nikad; ne mijenja se | `harness.recover` uspoređuje stanje sa zadnjim checkpointom |
| plan i brief koraka | zadnja verzija iz `history` | kad čovjek odobri novu (`plan_save`) | orkestrator brief uvijek čita iznova (`plan_step`), nikad iz razgovora; primjer: S-809 je ušao tek s v11 |
| `PLAN.md` | samo dok odgovara `plan.json` i stanju | nakon svake promjene plana ili stanja | ponovno se generira; `harness.recover` javlja `plan_md_stale` |
| upis u LOG | zauvijek, kao zapis u trenutku upisa | nikad; ispravak je novi upis (ODSTUPANJE, ODLUKA) | hash prije svakog upisa i u CI-ju |
| baza čuvara testova | od zadnjeg zelenog gatea | kad sljedeći zeleni gate izmjeri više testova | manji broj izvršenih ili veći broj preskočenih testova → crveni gate |
| rezultat evala | samo za skup i commit na kojem je izmjeren (`suite_sha256`, `repo_head` u `meta.json`) | kad se promijeni skup ili harness | CI `evals` odbija rezultat izmjeren na drugom skupu ili necommitanom harnessu |

**Selektivno čitanje.** Nitko ne čita cijelu memoriju. Orkestrator dobiva sažetak (`harness_status`),
jedan korak (`plan_step`) i zadnjih nekoliko upisa LOG-a (`log_tail`). Sub-agent dobiva samo brief svog
koraka i `last_error` prethodnog pokušaja. Stari pokušaji, tuđi koraci i trace nikad ne ulaze u njegov kontekst.

### 3. Nastavak nakon prekida

- Korak koji je pao usred rada ostaje `in_progress`. Novi `/lusql-step` zove `step_start`, a on vraća
  `resumed_after_failure: true`, povećava broj pokušaja i šalje `last_error` u brief.
- **Budžeti se ne resetiraju novom sesijom.** Broj pokušaja je na disku, a vremenski budžet se računa od
  `started_at` prvog pokušaja. Trošak pokušaja zbraja se iz **svih** traceova, jer korak može trajati kroz
  više sesija.
- Dvije sesije ne mogu pregaziti jedna drugu: spremanje s krivom očekivanom verzijom se odbija.
- **Ograničenje:** datoteke koje je sub-agent napisao pod `engine/` prije pada ne vraćaju se automatski.
  Sljedeći pokušaj ih vidi, a gate odlučuje jesu li dobre. Za čisti povratak služi Git, uz ljudsku odluku.

### 4. Oporavak: `python -m harness.recover`

Alat je namijenjen čovjeku, ne agentu: sub-agenti nemaju ljusku. Bez `--apply` samo dijagnosticira i ništa
ne mijenja. S `--apply` pita `[d/N]`, a prazan odgovor ili EOF znači ne.

| Kvar | Otkriva | Oporavak |
|---|---|---|
| `state.json` nedostaje, ne parsira se ili ne odgovara shemi | parsiranje i `HarnessState.from_json` | zadnji ispravni checkpoint |
| `state.json` mijenjan izvan harnessa | usporedba sa checkpointom iste verzije | zadnji ispravni checkpoint |
| pad između zapisa `state.json` i checkpointa | stanje je točno jednu verziju ispred zadnjeg checkpointa | dopisuje se checkpoint iz `state.json` |
| ostatak prekinutog atomskog zapisa (`*.tmp`) | datoteke `*.tmp` u `state/` | brisanje (prava datoteka nije ni bila zamijenjena) |
| `LOG.md` mijenjan nakon zadnjeg upisa harnessa | hash; verzija iz HEAD-a ima **zapisani** hash | vraćanje iz HEAD-a |
| `LOG.md` mijenjan, a nijedna poznata verzija nema zapisani hash | hash | **odbija** popravak: to je ljudska odluka (`git diff -- LOG.md`) |
| `plan.json` se ne parsira | parsiranje i `check_steps` | vraćanje iz HEAD-a, ako je tamo ispravan |
| `PLAN.md` ručno mijenjan | usporedba s `render_markdown(plan, stanje)` | generira se ponovno |
| korak prekinut usred rada | `current_step` je `in_progress` | nije šteta: samo uputa `/lusql-step S-xxx` |

Prije svake izmjene pokvarene datoteke se kopiraju u `state/recovery/<vrijeme>/`, pa se dokaz ne gubi. Nakon
popravka u LOG ide upis `OPORAVAK` s popisom radnji. Upis prolazi kroz `Logbook`, pa se ni oporavak ne
može dogoditi tiho.

## Dokazi

- **Sedam faza, sedam sesija:** svaka je znala gdje je stala samo iz stanja na disku ([dokazi §5](../dokazi.md)).
- **Testovi:**
  - `test_state.py`: verzija, checkpoint, zastarjelo stanje, nema ostataka tmp datoteka;
  - `test_logbook.py`: izmjena i brisanje LOG-a;
  - `test_workflow.py`: nastavak s `resumed_after_failure` i `last_error`;
  - `test_recover.py`: 11 testova, svaki kvar iz tablice; dijagnoza ništa ne mijenja; odbijanje kad je
    potrebna ljudska odluka; potvrda i EOF.
- **Eval:** D1 (v1) i D2 (v2, prekid na prvi alat sub-agenta, kriterij `interrupted_mid_step`).
- **Proba na stvarnim podacima** (2026-12-15, četiri svježa klona repozitorija nakon faze 6, stanje v104):

  | Scenarij | Dijagnoza (izlaz 1) | `--apply --yes` (izlaz 0) |
  |---|---|---|
  | `state.json` prepolovljen | `state_invalid` | vraćen checkpoint v104, zatim "Trajna memorija je zdrava" |
  | S-605 ručno prebačen u `blocked` | `state_mismatch` (sadržaj ≠ checkpoint iste verzije) | vraćen checkpoint v104 |
  | LOG "uljepšan" i u PLAN.md dopisan nepostojeći korak S-999 | `log_tampered` (HEAD ima zapisani hash), `plan_md_stale` | LOG vraćen iz HEAD-a, PLAN.md ponovno generiran |
  | obrisan checkpoint v104 i ostavljen `state.json.tmp` | `checkpoint_missing`, `tmp_leftover` | dopisan v104, tmp obrisan |

  Nakon svakog oporavka `git status` klona pokazuje samo `LOG.md` i `state/log.sha256` (upis OPORAVAK) te
  `state/recovery/` (kopije). Stvarni repozitorij: `python -m harness.recover` → zdravo, izlaz 0.

## Posljedice i ograničenja

- Checkpointi rastu linearno, oko 6–7 KB po verziji. Za ovaj projekt to je zanemarivo.
- `plan.json` nema vlastite checkpointe. `history` čuva tko je i što promijenio, ali ne i stari sadržaj
  koraka, pa se plan može vratiti samo iz Gita.
- Trace je ulančan hashom tek od popravka G3. Stariji događaji (faze 0–6) nemaju `prev`, pa za njih
  jamstvo daje samo Git. CI dopušta događaje bez lanca samo prije prvog ulančanog u istoj datoteci.
- Oporavak vraća stanje na zadnji checkpoint koji je napisao harness. Ako je harness sam zapisao krivo
  stanje, to nije kvar memorije nego greška u kodu, i rješava se popravkom koda i novim korakom.
