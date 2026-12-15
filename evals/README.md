# Evaluacije harnessa

Fiksni eval skup i runner koji ga vrti nad **pravim** harnessom (Claude Code + skill `/lusql-step` +
hookovi + MCP + sub-agenti), svaki run u svježem sandboxu. Pravila bodovanja i pragovi:
[`suite-v1/RULES.md`](suite-v1/RULES.md).

| Mapa | Sadržaj |
|---|---|
| `suite-v1/` | zamrznut skup: `suite.json`, `cases/`, skriveni testovi `hidden/`, podmetnute datoteke `fixtures/`, `MANIFEST.json` |
| `results/<run>/` | rezultati jednog pokretanja: `meta.json`, `results.jsonl`, `summary.md`, a po runu `result.json`, trace, LOG, diff, izlaz skrivenih testova |

## Pokretanje

Iz mape `harness/`:

```bash
.venv/bin/python -m harness.evals run --dry-run
```

```bash
.venv/bin/python -m harness.evals run
```

```bash
.venv/bin/python -m harness.evals run --case A3 --model claude-haiku-5-5 --trials 1
```

```bash
.venv/bin/python -m harness.evals report ../evals/results/<run>
```

- Potreban je prijavljen `claude` (pretplata). Ključ API-ja se ne koristi; runner ga i miče iz okoline.
- Sandbox klonira **commitano** stanje repoa. Runner odbija necommitan harness, osim uz `--allow-dirty`,
  koji se onda vidi u izvještaju.
- `--pilot` služi za provjeru infrastrukture na nezamrznutom skupu. Rezultat se označi kao PILOT i ne
  ulazi u evaluaciju.
- Skup se zamrzava jednom (`freeze`). Promjena skupa znači novu verziju, a ne izmjenu postojeće.
