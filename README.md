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
cd harness && python3 -m venv .venv && .venv/bin/pip install -e ".[dev]" && .venv/bin/pytest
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
| `traces` | trace nije ispravan JSONL (dopušten je samo nedovršen zadnji red sesije koja upravo radi) |
| `suites` | zamrznuti skup evaluacija je mijenjan nakon zamrzavanja |
| `evals` | zadnji pravi rezultat padne ispod praga iz `suite.json` ili je izmjeren na drugom skupu/necommitanom harnessu |
| `harness-tests` | pytest harnessa |
| `engine` | `./gradlew cleanTest build` pada ili nije izvršen ni jedan test (`--fast` ga preskače) |

Evaluacije s pravim modelom pokreću se lokalno (`evals/README.md`) jer traže prijavljeni `claude` CLI;
CI ne zove model, ali svaki put provjerava da njihovi rezultati i dalje prolaze pragove.

## Zamjenski put (bez Claude Code sesije)

Stariji vlastiti kontroler (`python -m harness bootstrap|run`, odluke 001 i 002) ostaje s testovima,
a `harness/harness/claude_code.py` služi za ponovljena headless pokretanja (`claude -p`) u evaluacijama.
