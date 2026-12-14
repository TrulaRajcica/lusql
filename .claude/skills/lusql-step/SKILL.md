---
name: lusql-step
description: Izvrši jedan korak plana lusql kroz harness — step_start, delegiranje sub-agentu, green gate koji pokreće harness, popravci do fix budžeta, stop & report. Koristi za "izvrši/napravi korak S-NNN".
argument-hint: S-NNN
disable-model-invocation: false
---

# /lusql-step $ARGUMENTS

Ti si orkestrator. Izvršavaš korak **$ARGUMENTS** isključivo kroz harness. Engine kod NE pišeš
sam, Gradle NE pokrećeš ljuskom, LOG.md/PLAN.md/state/ NE uređuješ izravno (hook to i odbija).

## Petlja (ponavljaj dok korak nije gotov ili blokiran)

1. **Start.** Pozovi `mcp__lusql-harness__step_start` sa `step_id: "$ARGUMENTS"`.
   - `ok: false` → javi čovjeku grešku (npr. ovisnost nije gotova, faza nije aktivna) i STANI.
   - `status: "blocked"` / `stop: true` → STOP & REPORT (vidi dolje).
   - Inače zapamti `agent`, `model`, `attempt`, `brief`, `last_error`.

2. **Delegiraj.** Pokreni sub-agenta alatom Agent:
   - `subagent_type` = `agent` iz step_start (npr. `storage-agent`)
   - `model` = alias iz `model`: claude-haiku-5-5 → `haiku`, claude-sonnet-5-5 → `sonnet`,
     claude-opus-5-5 → `opus` (tako harness eskalira model nakon 2 neuspjeha)
   - `prompt` = "Izvrši točno ovaj korak i ništa više." + `brief` doslovno
     + ako `last_error` postoji: "PRETHODNI POKUŠAJ NIJE PROŠAO GATE. Popravi uzrok u kodu, ne slabi
     testove:" + `last_error`
     + "Završi porukom DONE/FILES ili BLOCKED/MISSING."

3. **Pročitaj ishod sub-agenta.**
   - `BLOCKED:` → `mcp__lusql-harness__step_block` (`reason`, `missing` iz poruke) → STOP & REPORT.
   - `DONE:` → `mcp__lusql-harness__step_finish` sa `summary` (DONE redak) i `files` (FILES popis).
   - Ni jedno ni drugo (npr. potrošio poteze) → svejedno `step_finish` s onim što imaš; gate odlučuje.

4. **Odluka harnessa** (step_finish sam pokreće gate — ne vjeruj sub-agentu da je "prošlo"):
   - `status: "done"` → korak gotov. Javi kratko: korak, model, pokušaji, gate, cijena.
   - `status: "in_progress"` (gate crven) → natrag na 1. (novi pokušaj; izlaz gatea ide u `last_error`).
   - `status: "blocked"` → STOP & REPORT.

## STOP & REPORT
Ne pokušavaj zaobići budžet, ne mijenjaj plan, ne diraj testove. Javi čovjeku: koji korak, zašto
(poruka harnessa), što predlažeš (npr. pojasniti sučelje, promijeniti plan). Odblokiranje ide samo
preko `step_retry`, koji traži njegovo odobrenje.

## Ne radi
- ne piši u `engine/` sam, ne pokreći `./gradlew` ljuskom, ne uređuj LOG.md/PLAN.md/state/
- ne preskači step_finish (bez njega korak nije gotov i nije u LOG-u)
- ne mijenjaj tuđe testove da bi gate prošao
