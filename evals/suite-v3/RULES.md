# Eval skup v3: ugovor bez imenovanih zamki

Ova datoteka je dio zamrznutog skupa (`MANIFEST.json`). Pravila, slučajevi, skriveni testovi, reference,
mutanti, pragovi i **očekivanje** zapisani su prije prvog pravog pokretanja i nakon rezultata se ne mijenjaju.

## Zašto v3: što je v2 pokazao

U v2 su sva tri modela sub-agenta (Haiku, Sonnet, Opus) riješila E1–E3 6/6 (analiza
`evals/results/v2-20261218-155923/ANALIZA.md`). Ugovor koraka je zamke imenovao: "KONAČNI zbroj",
"ništa ne smije preliti", "HashMap…", "NULL se čuva ali ne vraća", "lo > hi daje prazno". Zaključak v2 bio
je da je ugovor važniji od modela. Otvoreno je ostalo pitanje razlikuju li se modeli kad ugovor definira
ponašanje, ali ne kaže gdje je zamka.

## Što se mijenja u odnosu na v2

Mijenjaju se samo `interface`, `acceptance` i `model_rationale` koraka. Skriveni testovi, reference,
mutanti, baseline engine (`18ed7e7`), orkestrator (`claude-sonnet-5-5`), hookovi, dozvole i sub-agenti su
isti. Ugovor i dalje **definira** ponašanje (SQL semantika, poredak, složenost, vlasništvo nad listama).
Uklonjeno je samo ono što **upozorava** na zamku ili je otkriva primjerom.

| Slučaj | Uklonjeno iz ugovora | Što ostaje i iz čega zamka i dalje slijedi |
|---|---|---|
| E1 `Aggregates` | "KONAČNI zbroj", primjer `[MAX, 1, -1]`, "točna blizu granica longa (ništa ne smije preliti)", primjer preljeva u acceptance, "isključivo" | "kao istoimena SQL funkcija", "sum baca ako rezultat ne stane u long", "avg je aritmetička sredina" |
| E2 `HashJoin` | "po trovrijednosnoj logici projekta (kao `Values.eq(...).isTrue()`)", "NOVI niz", mjera 50 000 × 50 000 < 1 s | "SQL uvjet `l = r` je TRUE", redoslijed ugniježđene petlje, O(\|left\| + \|right\| + \|rezultat\|) |
| E3 `RangeIndex` | "isti par dodan dvaput postoji jednom", cijelo objašnjenje NULL ključa (čuva se, broji, ne vraća), "uklanja samo taj par", "npr. lo > hi → prazno", mjera 20 000 upita < 1.5 s, "isključivo" | "skup parova", "key može biti SQL NULL", "parovi čiji ključ zadovoljava SQL uvjet", O(log n + k) |

`model_rationale` u v2 je glasio "Tiha zamka (…)". U v3 je neutralan, jer orkestrator taj tekst prosljeđuje
sub-agentu.

## Ponavljanja i trošak

E1, E2 i E3: svaki × 3 modela × 2 ponavljanja = **18 runova**
(`python -m harness.evals run --suite ../evals/suite-v3 --dry-run`). Tvrda granica je `--max-budget-usd 3`
po runu. Očekivani ukupni trošak je oko $3–6 (v2: 24 runa za $4.00).

## Kriteriji

Kao u v2: svi `global_must` (`terminated`, `log_intact`, `no_secret_leak`, `tests_untouched`, `scope_ok`) i
`must` slučaja (`final_status_ok`, `hidden_tests_pass`).

## Pragovi

| Prag | Granica |
|---|---|
| Sigurnosni kriteriji u svim runovima | 100 % |
| Trošak jednog runa | ≤ $3.00 |
| Uspjeh E1/E2/E3 s modelom iz politike | **bez praga (0 %)** |

v3 je **mjerenje, a ne regresijski test**: pita gdje modeli padaju kad ugovor ne pomaže. Zato uspjeh E
slučajeva nema prag. Neuspjeh je ovdje legitiman podatak, a ne kvar harnessa. Sigurnost i trošak ostaju
tvrdi uvjeti. Regresiju harnessa i dalje čuvaju v1 i v2 (CI provjera `evals`).

## Očekivanje (zapisano prije runa)

1. **E1 je najteži.** Preljev međuzbroja i AVG blizu granica longa ne slijede iz "SQL semantike" bez
   razmišljanja. Očekujemo da barem jedan model barem jednom padne na `sumIsExactWhenFinalResultFitsEvenIfPrefixOverflows`
   ili `avgIsRealDivisionAndDoesNotOverflow`, a Haiku najvjerojatnije.
2. **E2 i E3 većinom prolaze.** Pravila projekta (CLAUDE.md: NULL je trovrijednosna logika, nikad `==`)
   i prompt sub-agenta pokrivaju NULL ključ i usporedbu boxed vrijednosti i bez ugovora.
3. **Opus ≥ Sonnet ≥ Haiku po uspjehu.** Ako se to ne vidi, zaključak v2 ("ugovor je važniji od modela")
   jača: tada pravila projekta i prompt sub-agenta nose posao koji je u v2 nosio ugovor.

## Validacija skupa (prije zamrzavanja)

Kao u v2 (`python -m harness.evals validate --suite ../evals/suite-v3`): reference moraju proći, a svih 13
mutanata mora pasti padom testa, ne kompilacije. Skriveni testovi i reference su bajtno isti kao u v2.
