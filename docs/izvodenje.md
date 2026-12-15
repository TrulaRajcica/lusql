# Sažetak izvođenja gradnje

> Generirano naredbom `python -m harness.report --out docs/izvodenje.md` iz `runs/*.jsonl`, `LOG.md`,
> `state/` i `evals/results/`. Ne uređuje se ručno: nakon svake faze pokreni naredbu ponovno.

Stanje: verzija 122, faza 8 (planning), 2026-12-15T19:07:04+00:00.

Trošak je API-ekvivalent (cijene iz `harness/harness/models.py`) za **sub-agente**. Trošak glavne sesije
(orkestratora) nije u traceu, jer ga hookovi ne vide.

## Ukupno

| Mjera | Vrijednost |
|---|---|
| sesije gradnje | 8 (faza 0, faza 1, faza 2, faza 3, faza 4, faza 5, faza 6, faza 7) |
| koraci gotovi / u stanju | 52 / 52 |
| pokušaji ukupno | 52 |
| gotovo iz prvog pokušaja | 52 / 52 |
| stvarno vrijeme sesija gradnje | 278.7 min |
| trošak sub-agenata (trace) | $41.38 |
| trošak u stanju harnessa (`total_cost_usd`) | $41.38 |
| odbijanja hookova (deny) | 10 |

## Po fazi

Vrijeme sesije je od prvog do zadnjeg događaja u traceu, pa uključuje i čekanje na čovjeka. "Koraci" je zbroj trajanja koraka (step_start → zadnji step_finish), a "gate" je vrijeme unutar step_finish.

| Faza | Koraci | Pokušaji | Sesija (min) | Koraci (min) | Gate (s) | Čekanje na čovjeka (min) | Radnici | Planer | Recenzent | Ukupno | Deny | Ask |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 0 | 4 | 4 | 13.0 | 2.4 | 5 | 2.0 | $0.13 | $0.94 | $0.11 | $1.18 | 6 | 8 |
| 1 | 6 | 6 | 20.4 | 2.9 | 10 | 7.1 | $0.26 | $0.95 | $0.19 | $1.40 | 1 | 3 |
| 2 | 4 | 4 | 14.5 | 3.8 | 6 | 2.0 | $0.57 | $1.04 | $0.12 | $1.74 | 0 | 2 |
| 3 | 6 | 6 | 26.4 | 8.8 | 10 | 0.3 | $0.99 | $2.64 | $0.20 | $3.84 | 0 | 2 |
| 4 | 9 | 9 | 52.9 | 13.7 | 16 | 0.3 | $2.42 | $5.00 | $0.26 | $7.68 | 1 | 2 |
| 5 | 5 | 5 | 32.5 | 11.1 | 10 | 1.1 | $2.38 | $2.85 | $0.20 | $5.43 | 0 | 2 |
| 6 | 10 | 10 | 64.1 | 24.4 | 40 | 5.6 | $5.28 | $5.73 | $0.40 | $11.41 | 1 | 2 |
| 7 | 8 | 8 | 54.8 | 22.8 | 40 | 7.0 | $4.71 | $3.71 | $0.28 | $8.70 | 1 | 2 |

## Po modelu (koraci)

Model je onaj s kojim je korak završio. Trošak je zbroj radnika na tom koraku.

| Model | Koraci | Pokušaji | Trošak | Po koraku | Medijan trajanja (min) | Najdulji korak |
|---|---:|---:|---:|---:|---:|---|
| `claude-haiku-5-5` | 7 | 7 | $0.13 | $0.02 | 1.1 | S-610 (2.5 min) |
| `claude-opus-5-5` | 16 | 16 | $11.95 | $0.75 | 2.8 | S-704 (6.1 min) |
| `claude-sonnet-5-5` | 29 | 29 | $4.67 | $0.16 | 1.0 | S-609 (3.1 min) |

## Po ulozi (svi sub-agenti)

| Uloga | Pokretanja | Modeli | Trošak | Udio | Ukupno vrijeme (min) |
|---|---:|---|---:|---:|---:|
| planer | 9 | `claude-opus-5-5` | $22.86 | 55 % | 88.5 |
| radnik | 52 | `claude-haiku-5-5`, `claude-opus-5-5`, `claude-sonnet-5-5` | $16.75 | 40 % | 67.8 |
| recenzent | 9 | `claude-sonnet-5-5` | $1.77 | 4 % | 6.2 |

## Latencija

| Što | n | Medijan | p90 | Najdulje |
|---|---:|---:|---:|---:|
| korak (step_start → step_finish) | 52 | 1.3 min | 3.1 min | 6.1 min |
| gate po pozivu step_finish | 52 | 2 s | 5 s | 8 s |
| planer po pokretanju | 9 | 10.0 min | 19.2 min | 22.1 min |
| ljudsko odobrenje (ask → završetak alata) | 17 | 54 s | 3.0 min | 5.8 min |

## Neuspjesi i odstupanja

| Mjera | Vrijednost |
|---|---|
| ishodi koraka u LOG-u | PASS 52 |
| koraci s više pokušaja | nijedan |
| eskalacija modela (završni model ≠ planirani) | nijedna |
| koraci koji nisu gotovi | nijedan |
| odstupanja u LOG-u | S-001: Gradle wrapper 9.9.3 umjesto 8.14.3 (2026-12-14 15:00); Recenzija faze 1: PROBLEMI (2026-12-14 15:24); S-704: sitna proširenja izvan ugovora (obrambena) (2026-12-15 18:50) |
| recenzije faza | 1: PROBLEMI; 1: OK; 2: OK; 3: OK; 4: OK; 5: OK; 6: OK; 7: OK |
| pozivi alata s greškom | nijedan |
| ask bez završetka (odbijeno ili prekinuto) | nijedan |

**Odbijanja hookova po agentu i alatu:**

| Tko | Alat | Broj |
|---|---|---:|
| planner | `Grep` | 3 |
| planner | `Glob` | 2 |
| ui-agent | `Glob` | 2 |
| build-agent | `Glob` | 1 |
| engine-agent | `Grep` | 1 |
| test-agent | `Glob` | 1 |

**Najčešći razlozi:**

- 6× čitanje dopušteno samo pod ['CLAUDE.md', 'PLAN.md', 'docs', 'engine']: .
- 2× navedi parametar path: engine/ ili docs/ (ili Glob uzorak koji počinje s engine/) — pretraga cijelog projekta …
- 2× čitanje dopušteno samo pod ['CLAUDE.md', 'PLAN.md', 'docs', 'engine']: LOG.md

## Evaluacije

| Run | Skup | Pilot | Runova | Uspjeh | Infra prekid | Trajanje (min) | Najdulji run (min) | Trošak |
|---|---|---|---:|---:|---:|---:|---:|---:|
| pilot-v1-20261215-133355 | v1 | da | 1 | 0/1 | 0 | 0.0 | 0.0 | $0.00 |
| pilot-v1-20261215-133721 | v1 | da | 1 | 1/1 | 0 | 0.6 | 0.6 | $0.10 |
| v1-20261215-133909 | v1 | ne | 24 | 24/24 | 0 | 15.7 | 1.0 | $3.54 |
