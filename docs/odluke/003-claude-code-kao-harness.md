# 003 — Claude Code je harness

- **Datum:** 2026-12-14
- **Status:** prihvaćeno (odobrio nastavnik e-mailom 13.12.2026.)
- **Mijenja:** 001 (odluka 2: vlastiti kontroler na Anthropic SDK-u) i 002 (backend `claude -p`)

## Kontekst

Odluka 001 je "izvršni harness" iz specifikacije (§06, Part B) protumačila kao vlastiti
orkestrator u Pythonu koji zove Anthropic API, a Claude Code je odbacila kao "samo chat".
Specifikacija to ne traži: ne spominje ni API ni SDK. Traži pokretljivu petlju s budžetima,
alate i MCP, trajno stanje, odobrenja, automatizaciju, evaluacije i traceove.

Za API je potreban račun u Claude Consoleu, a fakultetska domena (algebra.hr) ne dopušta
samostalni račun. Zato je nastala odluka 002 (pozivi preko `claude -p`) i upit nastavniku.
Odgovor nastavnika (13.12.): Claude Code je sasvim u redu i on *jest* harness; ne treba graditi
vlastiti, nego sve izgraditi u njemu.

## Odluka

Orkestrator je **Claude Code sesija** pokrenuta u korijenu projekta. Harness je njegova
projektna konfiguracija plus naši alati:

| Dio harnessa | Gdje živi |
|---|---|
| Orkestrator | glavna Claude Code sesija; postupak je u skillovima `/lusql-step` i `/lusql-phase` |
| Sub-agenti po ulogama i modelima | `.claude/agents/*.md` (parser, storage, engine, test, ui, docs, build) |
| Alati i MCP | MCP server `lusql-harness` (`harness/harness/mcp_server.py`): gate, stanje koraka, LOG, plan |
| Sigurnost | `.claude/settings.json` (dozvole) + PreToolUse hook (`harness/harness/hooks.py` → `policy.py`) |
| Trajno stanje i nastavak | `state/state.json`, `state/plan.json`, PLAN.md, LOG.md — sve na disku, nova sesija nastavlja |
| Trace | hookovi upisuju svaki poziv alata i svaki sub-agent u `runs/<sesija>.jsonl` |
| Automatizacija i evaluacije | skillovi + ponovljena pokretanja preko `claude -p` (`harness/harness/claude_code.py`) |

Pravila koja ne smiju ovisiti o tome hoće li ih model poštivati provode se kodom, ne promptom:

- **Pisanje samo pod `engine/`** i zabrana čitanja `.env` provodi PreToolUse hook za sve
  sub-agente. Prepisivanje postojećeg testa traži odobrenje čovjeka.
- **LOG.md i `state/`** mijenjaju se samo MCP alatima (`log_append`, `step_start`, `step_finish`).
  LOG je append-only s hash lancem. Izravno uređivanje tih datoteka hook odbija.
- **Green gate** je MCP alat `run_gradle` s bijele liste naredbi. Korak se zatvara (`step_finish`)
  tek kad gate kaže zeleno; tvrdnja modela da je "prošlo" nije dovoljna.
- **Fix budžet**: `step_start` broji pokušaje; kad se potroše, alat vraća STOP i korak se blokira.

## Što se zadržava, a što ne

- Zadržava se: `policy.py`, `state.py`, `logbook.py`, `trace.py`, `gate.py`, `plan.py`
  (validacija plana i generiranje PLAN.md), MCP server, `claude_code.py` (headless pokretanja
  za evaluacije).
- Više nije glavni put: `controller.py`, `agent.py`, `orchestrator.py`, `llm.py`, `planner.py`
  i CLI naredbe `bootstrap`/`run`. Ostaju u repozitoriju s testovima kao dokaz razvoja i kao
  zamjenski put, ali se engine gradi kroz Claude Code.

## Posljedice

- Ne treba API ključ. Interaktivni rad koristi prijavu u Claude Code aplikaciji.
- Pojedinačne poteze modela bilježi Claude Code (transkript sesije); naš trace bilježi sve
  pozive alata, sub-agente, gate i odluke policyja, što je dovoljno za rekonstrukciju koraka.
- Evaluacije i ponovljena pokretanja (`claude -p`) trebaju važeću prijavu CLI-ja (`/login`).
