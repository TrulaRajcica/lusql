# AIAA — lusql

Projekt iz kolegija **AI agenti i automatizacija** (Algebra).

Dva dijela:

1. **`engine/`** — lusql, SQL engine od nule u Javi 21. Ne piše se ručno: grade ga sub-agenti harnessa.
2. **Harness = Claude Code** ([odluka 003](docs/odluke/003-claude-code-kao-harness.md)):
   glavna sesija je orkestrator, sub-agenti po ulogama i modelima rade korake, a naši alati u
   `harness/` (MCP server, hookovi, policy, stanje, LOG, trace) provode pravila u kodu.

Specifikacija: [`docs/spec/lusql.html`](docs/spec/lusql.html) (stroža verzija, po njoj radimo).
Odluke i obrazloženja: [`docs/odluke/`](docs/odluke/).

## Struktura

| Mapa | Sadržaj |
|---|---|
| `.claude/agents/` | sub-agenti: build, storage, parser, engine, test, ui, docs + planner i reviewer |
| `.claude/skills/` | postupci orkestratora: `/lusql-plan`, `/lusql-step`, `/lusql-phase`, `/lusql-status` |
| `.claude/settings.json` | dozvole (koji alati traže potvrdu čovjeka) i hookovi |
| `.mcp.json` | MCP server `lusql-harness` (gate, tijek koraka, LOG, plan) |
| `harness/` | Python alati: `mcp_server.py`, `workflow.py`, `hooks.py`, `policy.py`, `state.py`, `logbook.py`, `trace.py` |
| `engine/` | Java engine — prazan dok ga harness ne krene graditi |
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

## Zamjenski put (bez Claude Code sesije)

Stariji vlastiti kontroler (`python -m harness bootstrap|run`, odluke 001 i 002) ostaje s testovima,
a `harness/harness/claude_code.py` služi za ponovljena headless pokretanja (`claude -p`) u evaluacijama.
