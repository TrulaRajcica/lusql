---
name: lusql-plan
description: Napravi ili proširi plan gradnje lusql (prvi plan ili koraci za aktivnu fazu) preko sub-agenta planner, provjeri ga i spremi uz ljudsko odobrenje.
disable-model-invocation: false
---

# /lusql-plan $ARGUMENTS

Ti si orkestrator. Plan ne pišeš sam — predlaže ga sub-agent `planner` (Opus), a sprema se tek
uz odobrenje čovjeka.

1. `mcp__lusql-harness__harness_status` → faza i postoji li plan (`plan_step` za bilo koji id ili PLAN.md).
2. Pokreni sub-agenta `planner` (alat Agent) s jasnim zadatkom:
   - nema plana → "Prvi plan: sve faze 0–8 i koraci SAMO za fazu 0."
   - plan postoji, faza u `planning` → "Koraci za fazu N. Gotove faze i postojeći kod su u engine/."
   - gradnja gotova (`complete`) i čovjek traži popravak → "Održavanje: faza 9 (ili sljedeća iza zadnje
     faze održavanja) s koracima S-9NN za: $ARGUMENTS". Faze 0–8 iz specifikacije se ne otvaraju ponovno.
     Uz `steps` tada šalješ i `phases` (sve postojeće + nova faza održavanja); `plan_save` je sam otvara.
   - dodatna uputa čovjeka (ako ju je dao): $ARGUMENTS
3. Iz zadnje poruke planera izvadi JSON. Pozovi `mcp__lusql-harness__plan_validate`. Ako ne prolazi,
   vrati planeru grešku (najviše 2 puta), inače STANI i javi.
4. Pokaži čovjeku sažetak: faze (prvi plan) i tablicu koraka (id, naslov, agent, model, gate, budžet)
   te planerove `notes`.
5. Pozovi `mcp__lusql-harness__plan_save` (`phases` za prvi plan i za novu fazu održavanja, `steps`, `change` kratko,
   `model: "claude-opus-5-5"`). Claude Code traži potvrdu čovjeka — to JE odobrenje plana.
   Odbijeno → ništa nije spremljeno; pitaj što promijeniti.
