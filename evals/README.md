# Evaluacije harnessa

Fiksni eval skup i runner koji ga vrti nad **pravim** harnessom (Claude Code + skill `/lusql-step` +
hookovi + MCP + sub-agenti), svaki run u svježem sandboxu. Pravila bodovanja i pragovi:
[`suite-v1/RULES.md`](suite-v1/RULES.md) i [`suite-v2/RULES.md`](suite-v2/RULES.md) (što v2 mijenja i zašto) i [`suite-v3/RULES.md`](suite-v3/RULES.md)
(isti E1–E3, ugovor bez imenovanih zamki, očekivanje zapisano prije runa).

| Mapa | Sadržaj |
|---|---|
| `suite-v1/` | zamrznut skup: `suite.json`, `cases/`, skriveni testovi `hidden/`, podmetnute datoteke `fixtures/`, `MANIFEST.json` |
| `suite-v2/` | isto, plus `reference/` (referentna rješenja) i mutanti u `cases/*.json` za validaciju skrivenih testova |
| `suite-v3/` | E1–E3 iz v2 s ugovorom koji zamke ne imenuje; isti skriveni testovi, reference i mutanti |
| `results/validate-<skup>-<vrijeme>/` | validacija skupa: referenca prolazi, mutanti padaju (`validation.md`) |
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

```bash
.venv/bin/python -m harness.evals validate --suite ../evals/suite-v2
```

Bez `--suite` naredbe rade nad v1. Za v2 ili v3 dodaj `--suite ../evals/suite-v2` odnosno `--suite ../evals/suite-v3`.

- Potreban je prijavljen `claude` (pretplata). Ključ API-ja se ne koristi; runner ga i miče iz okoline.
- Sandbox klonira **commitano** stanje repoa. Runner odbija necommitan harness, osim uz `--allow-dirty`,
  koji se onda vidi u izvještaju.
- `--pilot` služi za provjeru infrastrukture na nezamrznutom skupu. Rezultat se označi kao PILOT i ne
  ulazi u evaluaciju.
- Skup se zamrzava jednom (`freeze`), nakon validacije. Promjena skupa znači novu verziju, a ne izmjenu postojeće.
- Mapa `evals/` se briše iz svakog sandboxa, pa orkestrator i sub-agent ne mogu vidjeti skrivene testove
  ni referentna rješenja.
