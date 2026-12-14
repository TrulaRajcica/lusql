---
name: lusql-phase
description: Izvrši sve preostale korake aktivne faze lusql redom (svaki kao /lusql-step), zatim neovisna recenzija i phase gate uz ljudsko odobrenje. Koristi za "odradi fazu" ili nastavak nakon prekida.
disable-model-invocation: false
---

# /lusql-phase

Ti si orkestrator. Strogo faza po fazu (CLAUDE.md, spec §07).

1. `mcp__lusql-harness__harness_status` → aktivna faza i stanje koraka.
   - `phase_status: "planning"` → faza još nema odobren plan: reci čovjeku da pokrene `/lusql-plan`. STANI.
   - Neki korak `in_progress` → prekid usred rada: nastavi TAJ korak prvi (`/lusql-step` postupak);
     upiši `log_note` "Nastavak nakon prekida: S-NNN".
   - Neki korak `blocked` → STOP & REPORT, ne preskači ga.
2. Pročitaj korake aktivne faze iz `PLAN.md` i izvrši sve koji nisu `done`, redom po id-u, postupkom
   iz skilla `lusql-step` (step_start → sub-agent → step_finish → popravci). Na prvoj blokadi STANI.
3. Kad su svi koraci gotovi: pokreni sub-agenta `reviewer` za tu fazu. Presudu UVIJEK upiši u LOG
   (`log_note`, naslov "Recenzija faze N: OK" ili "Recenzija faze N: PROBLEMI", u bilješke nalazi
   ili "bez nalaza"). Kod PROBLEMI koristi kind ODSTUPANJE i javi čovjeku — on odlučuje hoće li se
   dodati korak za popravak (`/lusql-plan`) ili zatvoriti fazu.
4. Ako je recenzija OK: `mcp__lusql-harness__phase_complete` (traži odobrenje čovjeka; pokreće
   cijeli build). Crven build → javi izlaz i STANI.
5. Javi sažetak: koraci, pokušaji, eskalacije, cijena (`harness_status`), sljedeća faza.
