# AIAA — lusql

Projekt iz kolegija **AI agenti i automatizacija** (Algebra).

Dva dijela:

1. **`engine/`** — lusql, SQL engine od nule u Javi 21. Ne piše se ručno: gradi ga harness.
2. **`harness/`** — orkestrator u Pythonu koji planira posao, šalje korake sub-agentima,
   provjerava ih kroz green gate i sve bilježi (PLAN.md, LOG.md, traceovi u `runs/`).

Specifikacija: [`docs/spec/lusql.html`](docs/spec/lusql.html) (stroža verzija, po njoj radimo).
Odluke i obrazloženja: [`docs/odluke/`](docs/odluke/).

## Struktura

| Mapa | Sadržaj |
|---|---|
| `docs/spec/` | originalni dokumenti zadatka |
| `docs/odluke/` | zapisi odluka (ADR) |
| `harness/` | orkestrator: kontroler, stanje, policy, budžeti, zapisivanje |
| `engine/` | Java engine — prazan dok ga harness ne krene graditi |
| `state/` | `state.json` i checkpointi harnessa |
| `runs/` | JSONL traceovi svakog pokretanja |
| `PLAN.md`, `LOG.md` | generira ih harness, ne pišu se ručno |

## Pokretanje harnessa

```bash
cd harness
python3 -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
pytest
python -m harness status
```

Pristup modelu (odluka [002](docs/odluke/002-backend-claude-code.md)):

- `--backend claude-code` (zadano): koristi prijavu u Claude Code (`claude`, pa `/login`), bez API ključa.
- `--backend api`: `ant auth login` ili `ANTHROPIC_API_KEY` u `.env` (vidi `.env.example`).
