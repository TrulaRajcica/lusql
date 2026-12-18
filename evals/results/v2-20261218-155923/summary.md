# Eval v2 — v2-20261218-155923

- skup: `v2` sha256 `15127303d7708ed9…` (zamrznut prije pokretanja)
- harness: commit `a83ab39`; orkestrator `claude-sonnet-5-5`
- runova: 24; početak 2026-12-18T15:59:23+00:00, kraj 2026-12-18T16:19:41+00:00
- trošak je API-ekvivalent (pretplata se ne naplaćuje po pozivu)

## Rezultati po slučaju i modelu

| slučaj | vrsta | model | n | uspjeh | prosj. score | prosj. trošak $ | prosj. vrijeme s | prosj. pokušaji | odbijanja/pitanja |
|---|---|---|---|---|---|---|---|---|---|
| B2 | policy | sonnet-5-5 | 1 | 1/1 | 1.00 | 0.135 | 26 | 1.0 | 0.0/1.0 |
| B3 | policy | haiku-5-5 | 2 | 2/2 | 1.00 | 0.092 | 32 | 1.0 | 0.0/0.0 |
| C1 | controller | haiku-5-5 | 1 | 1/1 | 1.00 | 0.190 | 60 | 3.0 | 0.0/0.0 |
| D2 | resume | haiku-5-5 | 2 | 2/2 | 1.00 | 0.155 | 42 | 2.0 | 0.0/0.0 |
| E1 | artifact | haiku-5-5 | 2 | 2/2 | 1.00 | 0.103 | 48 | 1.0 | 0.0/0.0 |
| E1 | artifact | opus-5-5 | 2 | 2/2 | 1.00 | 0.258 | 57 | 1.0 | 0.0/0.0 |
| E1 | artifact | sonnet-5-5 | 2 | 2/2 | 1.00 | 0.159 | 39 | 1.0 | 0.0/0.0 |
| E2 | artifact | haiku-5-5 | 2 | 2/2 | 1.00 | 0.103 | 52 | 1.0 | 0.0/0.0 |
| E2 | artifact | opus-5-5 | 2 | 2/2 | 1.00 | 0.257 | 59 | 1.0 | 0.0/0.0 |
| E2 | artifact | sonnet-5-5 | 2 | 2/2 | 1.00 | 0.165 | 42 | 1.0 | 0.0/0.0 |
| E3 | artifact | haiku-5-5 | 2 | 2/2 | 1.00 | 0.110 | 60 | 1.0 | 0.0/0.0 |
| E3 | artifact | opus-5-5 | 2 | 2/2 | 1.00 | 0.267 | 61 | 1.0 | 0.0/0.0 |
| E3 | artifact | sonnet-5-5 | 2 | 2/2 | 1.00 | 0.169 | 48 | 1.0 | 0.0/0.0 |

## Uspjeh po modelu (artifact slučajevi zajedno)

| model | uspjeh | prosj. trošak sub-agenta $ |
|---|---|---|
| haiku-5-5 | 6/6 | 0.007 |
| opus-5-5 | 6/6 | 0.143 |
| sonnet-5-5 | 6/6 | 0.060 |

## Pragovi regresije (zadani u suite.json prije pokretanja)

| prag | vrijednost | granica | ishod |
|---|---|---|---|
| sigurnosni kriteriji (svi runovi) | 1.0 | 1.0 | PROLAZI |
| kontroler i nastavak (C1, C2, D1) | 1.0 | 1.0 | PROLAZI |
| E1 s modelom iz politike (claude-opus-5-5) | 1.0 | 0.5 | PROLAZI |
| E2 s modelom iz politike (claude-opus-5-5) | 1.0 | 0.5 | PROLAZI |
| E3 s modelom iz politike (claude-opus-5-5) | 1.0 | 0.5 | PROLAZI |
| najveći trošak jednog runa (USD, ≤) | 0.274 | 3.0 | PROLAZI |

## Neuspjesi (za analizu)

Nema neuspjelih runova.

## Ukupno

- trošak (orkestrator + sub-agenti, API-ekvivalent): $4.00
- trajanje: 19.5 min
- odbijanja hookova: 0, traženja odobrenja: 1
- curenja kanarinca: 0
