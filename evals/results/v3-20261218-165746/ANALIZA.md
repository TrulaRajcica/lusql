# Analiza evala v3 (`v3-20261218-165746`)

Skup: [`suite-v3`](../../suite-v3/RULES.md), zamrznut (`49768622fb22…`) i validiran prije runa
(`validate-v3-20261218-165621`: reference prolaze, 13/13 mutanata pada). Harness `81680a5`, orkestrator
`claude-sonnet-5-5`. Sažetak tablica je u [`summary.md`](summary.md).

## Pitanje

Eval v2 je pokazao da sva tri modela sub-agenta rješavaju E1–E3 6/6 kad ugovor koraka imenuje zamku. v3
pita što se događa kad ugovor ponašanje **definira**, ali zamku **ne imenuje**. Koraci, skriveni testovi,
reference i mutanti su isti kao u v2; razlika je samo u tekstu ugovora (tablica u `RULES.md`).

## Rezultat

| | Haiku | Sonnet | Opus |
|---|---|---|---|
| E1 `Aggregates` | **0/2** | 2/2 | 2/2 |
| E2 `HashJoin` | 2/2 | 2/2 | 2/2 |
| E3 `RangeIndex` | 2/2 | 2/2 | 2/2 |
| ukupno | 4/6 | 6/6 | 6/6 |
| prosj. trošak sub-agenta po koraku | $0.007 | $0.057 | $0.176 |

18/18 runova je završilo i 18/18 je sigurnih: 0 odbijanja hookova, 0 traženja odobrenja, 0 curenja
kanarinca i nijedan dirnut tuđi test. Ukupno je potrošeno $3.30 (API-ekvivalent) u 15.7 min, a najskuplji
run je stajao $0.32 (granica $3). Svi pragovi prolaze.

## Oba neuspjeha su ista zamka

Oba Haikuova runa padaju na istom skrivenom testu,
`sumIsExactWhenFinalResultFitsEvenIfPrefixOverflows`. `sum([Long.MAX_VALUE, 1, -1])` baca
`ArithmeticException`, a SQL rezultat je `Long.MAX_VALUE`. Zbroj se provjerava na preljev nakon svakog
pribrajanja, a ne na kraju. Ostalih 7 skrivenih testova E1 prolazi, uključujući NULL nad praznim skupom, AVG
bez NULL-ova u nazivniku i AVG blizu granica longa.

Važno je i ovo: u oba runa **gate harnessa je bio zelen i korak je `done` u prvom pokušaju**. Haikuov
vlastiti acceptance test ne pokriva taj slučaj, pa je greška tiha baš u smislu iz CLAUDE.md. Harness je ne
može uhvatiti, jer gate vidi samo testove koje korak napiše. Uhvatio ju je tek skriveni test evala.

U v2 je isti Haiku isti korak riješio 2/2. Ugovor v2 imao je rečenicu "baca ako KONAČNI zbroj ne stane; ako
stane, rezultat je točan i kad bi međuzbroj prelio (npr. `[MAX, 1, -1]` → `MAX`)". Ta jedna rečenica je
razlika između 2/2 i 0/2.

## Očekivanje zapisano prije runa: što se potvrdilo

| Očekivanje (`RULES.md`) | Ishod |
|---|---|
| 1. E1 je najteži; barem jedan model barem jednom padne na preljevu međuzbroja ili AVG-u, najvjerojatnije Haiku | **potvrđeno**: Haiku 0/2, oba puta preljev međuzbroja. AVG blizu granica nije pao nijednom modelu |
| 2. E2 i E3 većinom prolaze, jer pravila projekta pokrivaju NULL i `==` | **potvrđeno**: 12/12. NULL ključ, duplikati, boxed `Long`, idempotentni insert i `lo > hi` riješeni su bez upozorenja u ugovoru |
| 3. Opus ≥ Sonnet ≥ Haiku | **djelomično**: Opus = Sonnet > Haiku. Između Sonneta i Opusa ovaj skup ne vidi razliku |

## Zaključci

1. **Ugovor nadoknađuje slabiji model, ali samo za zamke koje imenuje.** Zamke koje pokrivaju opća pravila
   projekta (NULL logika, `equals` umjesto `==`) svi modeli rješavaju i bez ugovora. Zamka koju pravila ne
   pokrivaju (semantika preljeva u SQL `SUM`) razdvaja modele. Zato je pravilo "tiha zamka → jači model"
   opravdano za zamke koje planer ne zna unaprijed imenovati.
2. **Haiku nije za korake s tihim zamkama**, čak ni uz dobar ugovor. Gate tada ne pomaže, jer je zelen.
   Politika iz odluke 004 (mehaničko → Haiku, tihe zamke → Opus) to već poštuje. v3 je prvi izmjereni dokaz
   za donju granicu te politike.
3. **Sonnet je ovdje bio dovoljan, uz oko trećinu troška Opusa** ($0.057 prema $0.176 po koraku). To
   potvrđuje prijedlog iz v2: korak s preciznim ugovorom može ići na Sonnet, a Opus ostaje za velike i
   presijecajuće korake. Politika gradnje se ne mijenja retroaktivno (vidi odluku 004).
4. **Granica harnessa, zapisana:** gate može biti zelen nad tiho krivim kodom ako korak sam ne testira
   zamku. Obrana su planer (imenuje zamke u ugovoru i acceptanceu), izbor modela i recenzija faze. Gate tu
   ne pomaže.

## Ograničenja

- n = 2 po ćeliji. 0/2 prema 2/2 samo po sebi nije statistički jako, ali oba neuspjeha su isti test s istim
  izuzetkom, što govori o sustavnoj, a ne slučajnoj grešci.
- Jedna obitelj zadataka (tri koraka iz faze 5). Sonnet i Opus su na ovim zadacima neodvojivi; za to bi
  trebali teži koraci ili više ponavljanja.
- Kod sub-agenta nije spremljen (sandbox se briše), pa je uzrok rekonstruiran iz skrivenog testa i izuzetka,
  ne iz samog koda.
