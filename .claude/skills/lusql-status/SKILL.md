---
name: lusql-status
description: Kratki pregled gradnje lusql — faza, koraci, blokade, trošak i zadnji upisi u LOG.md.
disable-model-invocation: false
---

# /lusql-status

1. `mcp__lusql-harness__harness_status` i `mcp__lusql-harness__log_tail` (40 redaka).
2. Javi u nekoliko redaka: aktivna faza i stanje, koraci (gotovo / u tijeku / blokirano), ukupni
   trošak, zadnji upis u LOG i što je sljedeći korak (`/lusql-plan`, `/lusql-step S-NNN` ili `/lusql-phase`).
Ne mijenjaj ništa.
