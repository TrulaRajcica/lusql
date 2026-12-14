# CLAUDE.md — pravila projekta lusql

Projekt iz kolegija AI agenti i automatizacija. Specifikacija je `docs/spec/lusql.html`
(stroža verzija) i ona je izvor istine. Ovdje su pravila koja vrijede za sve agente,
i za orkestrator i za sub-agente.

## Dva odvojena dijela

- **Harness = Claude Code** (odluka `docs/odluke/003`): orkestrator je glavna sesija, postupak je u
  skillovima `/lusql-step` i `/lusql-phase`, sub-agenti su u `.claude/agents/`, dozvole i hookovi u
  `.claude/settings.json`, alati u MCP serveru `lusql-harness`. Python u `harness/` su naši alati
  (MCP, hookovi, policy, state, LOG, trace) i smije se pisati uz pomoć AI asistenta.
- `engine/` — lusql (Java 21, Gradle, JUnit 5). **Pišu ga isključivo sub-agenti harnessa**, kroz
  korake iz PLAN.md. Nitko ne piše engine kod ručno ni mimo harnessa — ni glavna sesija.

## Pravila za engine (sub-agenti)

1. Radi točno korak koji si dobio. Ne diraj ništa što je pod "out of scope".
2. Ako je sučelje nejasno ili nedovoljno specificirano: STANI i prijavi što nedostaje. Ne izmišljaj opseg.
3. Kod i test idu zajedno. Svaki korak napiše svoj acceptance test i pokrene ga.
4. Nikad ne slabi, ne briši i ne preskači postojeće testove da bi gate prošao.
5. Paket: `com.algebra.lusql`, raspored mapa kao u specifikaciji §03.
6. Vrijednosti se uspoređuju samo preko `equals()`/`compareTo()`, nikad `==`.
7. NULL je trovrijednosna logika: red prolazi WHERE samo na točno TRUE.
8. RID-ovi su stabilni: brisanje = tombstone, nikad `List.remove(i)` na živoj tablici.

## Pravila za orkestrator

1. Strogo faza po fazu (spec §07). Faza ne počinje dok prethodna nije zelena.
2. Korak je GOTOV samo kad: compile prolazi + acceptance test prolazi + svi niži testovi prolaze + rezultat odgovara cilju.
3. Pokvaren korak: najviše onoliko pokušaja koliko piše u fix budžetu, zatim STANI i prijavi.
4. LOG.md je append-only i piše se odmah nakon svakog koraka, ISKLJUČIVO alatima MCP servera (`log_note`,
   `step_start`/`step_finish`/`step_block`, `plan_save`, `phase_complete`). LOG.md i `state/` se nikad ne uređuju izravno.
5. Promjena plana ili sučelja, diranje testova, završetak faze i sve destruktivno traži ljudsko odobrenje.
6. Svaki poziv alata i sub-agenta ide u trace (`runs/<sesija>.jsonl`) — to rade hookovi automatski.
7. Glavna sesija ne piše kod enginea: svaki korak delegira odgovarajućem sub-agentu, a zatim
   SAMA pokrene green gate (`run_gradle`) — tvrdnji sub-agenta da je test prošao ne vjeruje se.

## Odabir modela (zadano, harness ga može eskalirati)

| Vrsta posla | Model |
|---|---|
| Mehanički posao, scaffolding, dokumentacija | `claude-haiku-5-5` |
| Većina koraka (catalog, storage, obična pravila parsera, testovi) | `claude-sonnet-5-5` |
| Tihe zamke (precedencija, NULL, joinovi, indeksi, buffer pool) | `claude-opus-5-5` |

## Konvencije

- Commit poruke kratke, na hrvatskom, u prošlom vremenu ("dodano", ne "dodaj").
- Tajne samo u `.env`, koji nikad ne ide u Git.
