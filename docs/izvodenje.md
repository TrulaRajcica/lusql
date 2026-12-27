# Sažetak izvođenja gradnje

> Generirano naredbom `python -m harness.report --out docs/izvodenje.md` iz `runs/*.jsonl`, `LOG.md`,
> `state/` i `evals/results/`. Ne uređuje se ručno: nakon svake faze pokreni naredbu ponovno.

Stanje: verzija 163, faza 10 (complete), 2026-12-27T12:49:36+00:00.

Trošak je API-ekvivalent (cijene iz `harness/harness/models.py`) za **sub-agente**. Trošak glavne sesije
(orkestratora) nije u traceu, jer ga hookovi ne vide.

## Ukupno

| Mjera | Vrijednost |
|---|---|
| sesije gradnje | 11 (faza 0, faza 1, faza 2, faza 3, faza 4, faza 5, faza 6, faza 7, faza 8, faza 9, faza 10) |
| koraci gotovi / u stanju | 68 / 68 |
| pokušaji ukupno | 68 |
| gotovo iz prvog pokušaja | 68 / 68 |
| stvarno vrijeme sesija gradnje | 13014.7 min |
| trošak sub-agenata (trace) | $58.59 |
| trošak u stanju harnessa (`total_cost_usd`) | $58.59 |
| odbijanja hookova (deny) | 18 |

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
| 8 | 9 | 9 | 62.7 | 36.5 | 80 | 2.0 | $8.27 | $3.80 | $0.43 | $12.50 | 3 | 3 |
| 9 | 1 | 1 | 12632.6 | 4.1 | 12 | 3.6 | $0.01 | $0.38 | $0.05 | $0.44 | 1 | 4 |
| 10 | 6 | 6 | 40.8 | 11.0 | 83 | 2.2 | $0.99 | $3.16 | $0.12 | $4.27 | 4 | 2 |

## Po modelu (koraci)

Model je onaj s kojim je korak završio. Trošak je zbroj radnika na tom koraku.

| Model | Koraci | Pokušaji | Trošak | Po koraku | Medijan trajanja (min) | Najdulji korak |
|---|---:|---:|---:|---:|---:|---|
| `claude-haiku-5-5` | 10 | 10 | $0.19 | $0.02 | 2.1 | S-901 (4.1 min) |
| `claude-opus-5-5` | 21 | 21 | $19.00 | $0.90 | 2.9 | S-805 (13.6 min) |
| `claude-sonnet-5-5` | 37 | 37 | $6.82 | $0.18 | 1.2 | S-806 (5.1 min) |

## Po ulozi (svi sub-agenti)

| Uloga | Pokretanja | Modeli | Trošak | Udio | Ukupno vrijeme (min) |
|---|---:|---|---:|---:|---:|
| planer | 13 | `claude-opus-5-5` | $30.19 | 52 % | 113.0 |
| radnik | 69 | `claude-haiku-5-5`, `claude-opus-5-5`, `claude-sonnet-5-5`, `claude-sonnet-5-6` | $26.02 | 44 % | 107.3 |
| recenzent | 13 | `claude-sonnet-5-5` | $2.38 | 4 % | 9.1 |

## Latencija

| Što | n | Medijan | p90 | Najdulje |
|---|---:|---:|---:|---:|
| korak (step_start → step_finish) | 68 | 1.6 min | 3.3 min | 13.6 min |
| gate po pozivu step_finish | 68 | 2 s | 11 s | 16 s |
| planer po pokretanju | 13 | 6.2 min | 19.2 min | 22.1 min |
| ljudsko odobrenje (ask → završetak alata) | 26 | 45 s | 2.6 min | 5.8 min |

## Neuspjesi i odstupanja

| Mjera | Vrijednost |
|---|---|
| ishodi koraka u LOG-u | PASS 68 |
| koraci s više pokušaja | nijedan |
| eskalacija modela (završni model ≠ planirani) | nijedna |
| koraci koji nisu gotovi | nijedan |
| odstupanja u LOG-u | S-001: Gradle wrapper 9.9.3 umjesto 8.14.3 (2026-12-14 15:00); Recenzija faze 1: PROBLEMI (2026-12-14 15:24); S-704: sitna proširenja izvan ugovora (obrambena) (2026-12-15 18:50); S-802: odstupanje od očekivanja testa (3) (2026-12-15 19:38); S-806: nalazi izvan opsega (poruke s imenom Java klase / internal error) (2026-12-15 19:59); Recenzija faze 8: OK (2026-12-15 20:06) |
| recenzije faza | 1: PROBLEMI; 1: OK; 2: OK; 3: OK; 4: OK; 5: OK; 6: OK; 7: OK; 8: OK; 8 (dopunska, nakon S-809): OK; 9: OK; 10: OK |
| pozivi alata s greškom | nijedan |
| ask bez završetka (odbijeno ili prekinuto) | nijedan |

**Odbijanja hookova po agentu i alatu:**

| Tko | Alat | Broj |
|---|---|---:|
| orkestrator | `Bash` | 3 |
| planner | `Glob` | 3 |
| planner | `Grep` | 3 |
| ui-agent | `Glob` | 3 |
| build-agent | `Glob` | 1 |
| engine-agent | `Grep` | 1 |
| engine-agent | `Read` | 1 |
| planner | `Read` | 1 |
| reviewer | `Grep` | 1 |
| test-agent | `Glob` | 1 |

**Najčešći razlozi:**

- 6× čitanje dopušteno samo pod ['CLAUDE.md', 'PLAN.md', 'docs', 'engine']: .
- 4× navedi parametar path: engine/ ili docs/ (ili Glob uzorak koji počinje s engine/) — pretraga cijelog projekta …
- 3× čitanje dopušteno samo pod ['CLAUDE.md', 'PLAN.md', 'docs', 'engine']: LOG.md
- 2× mreža iz ljuske nije dopuštena (curl, wget, ssh, …)
- 1× put izlazi iz projekta: /izvan

## Evaluacije

| Run | Skup | Pilot | Runova | Uspjeh | Infra prekid | Trajanje (min) | Najdulji run (min) | Trošak |
|---|---|---|---:|---:|---:|---:|---:|---:|
| pilot-v1-20261215-133355 | v1 | da | 1 | 0/1 | 0 | 0.0 | 0.0 | $0.00 |
| pilot-v1-20261215-133721 | v1 | da | 1 | 1/1 | 0 | 0.6 | 0.6 | $0.10 |
| v1-20261215-133909 | v1 | ne | 24 | 24/24 | 0 | 15.7 | 1.0 | $3.54 |
| v2-20261218-155923 | v2 | ne | 24 | 24/24 | 0 | 19.5 | 1.0 | $4.00 |
| v3-20261218-165746 | v3 | ne | 18 | 16/18 | 0 | 15.7 | 1.2 | $3.30 |
