# 004 — Odabir modela: usmjeravanje po vrsti posla i eskalacija

- **Datum:** 2026-12-15
- **Status:** prihvaćeno; politika vrijedi od faze 0, ovdje je zapisana i potkrijepljena mjerenjima
  (faze 0–5 i eval v1)
- **Povezano:** CLAUDE.md (tablica modela), `harness/harness/models.py`, eval v1
  (`evals/results/v1-20261215-133909/`)

## Kontekst

Spec (§06, §07) traži da harness bira model po koraku i to obrazloži. Tri su opcije. Model
"za sve" je ili preskup (Opus) ili prerizičan (Haiku). Ručni odabir po koraku je nedosljedan
i ne ostavlja trag. Treća je pravilo koje se provodi kodom i ostavlja dokaz.

Kod ovog enginea najskuplje greške nisu one koje ruše build. Najskuplje su **tihe zamke**:
- kriva precedencija operatora,
- NULL logika s dvije vrijednosti,
- RID koji se pomakne nakon `List.remove`,
- vezanje dvosmislenog stupca na prvi pogodak,
- indeks koji nije sinkroniziran s tablicom.

Sve one prolaze naivne testove i tiho vraćaju krive podatke. Tamo jači model vrijedi svoje
cijene, a drugdje ne.

## Odluka

### 1. Osnovni model bira planer, po vrsti posla

| Vrsta posla | Model | Primjeri iz plana |
|---|---|---|
| mehanički, potpuno specificiran posao; scaffolding; dokumentacija | `claude-haiku-5-5` | S-001 Gradle kostur, S-101 `Type` enum, S-306 GRAMMAR.md |
| većina koraka: catalog, storage, obična pravila parsera, executor, testovi | `claude-sonnet-5-5` | S-102..S-105, S-301, S-405..S-409, S-501, S-503 |
| tihe zamke: precedencija, NULL, RID-ovi, joinovi, indeksi, buffer pool | `claude-opus-5-5` | S-203 tombstoneovi, S-303 precedencija, S-402/S-403 Bool3, S-502 dvosmisleni stupci, S-504 redoslijed joinova |

Svaki korak u `state/plan.json` ima polja `model` i `model_rationale`. Planer mora navesti
**zašto**: koja zamka, koji odjeljak specifikacije. Dva primjera iz stvarnog plana:

> **S-502 (Opus):** "ambiguity trap (§04): vezanje na prvi pogodak ne baca grešku nego tiho
> vraća krive podatke; uz to offseti spojenog reda i vidljivost ON klauzula moraju biti točni
> jer o njima ovise S-503/S-504."
>
> **S-101 (Haiku):** "Mehanički, potpuno specificiran enum s dvije metode."

### 2. Eskalaciju radi harness, ne model

`models.model_for_attempt`:
- Pokušaji 1 i 2 idu na osnovnom modelu.
- Pokušaj 3 ide jedan stupanj jače: Haiku → Sonnet → Opus. Opus ostaje Opus.

Odluku donosi `step_start` u kodu i upisuje model u stanje koraka. Orkestrator je samo
prenosi sub-agentu kao alias (`haiku`/`sonnet`/`opus`). Model ne može sam sebe "unaprijediti"
niti preskočiti eskalaciju. Nakon fix budžeta korak se blokira (STOP & REPORT) i ne eskalira
dalje.

### 3. Uloge izvan koraka imaju fiksan model

| Uloga | Model | Zašto |
|---|---|---|
| planer | Opus | Greška u planu (krivo sučelje, propuštena zamka, kriva ovisnost) širi se na svaki korak faze. Brief mora biti izvršna specifikacija s točnim potpisima i porukama grešaka. |
| recenzent | Sonnet | Samo čita i uspoređuje kod s ugovorom koraka. Neovisnost mu daje to što nije pisao kod, a ne veći model. |
| sub-agent po koraku | iz plana (gore) | — |

### 4. Stvarni model se provjerava, ne pretpostavlja

Hook `SubagentStop` iz transkripta sub-agenta čita model koji je **stvarno** odgovarao, njegove
tokene i cijenu, pa to upisuje u trace (`subagent.stop`). Eval kriterij `attempt_models_ok`
uspoređuje te modele s politikom po pokušaju.

## Dokazi

### Gradnja, faze 0–5: 34 koraka, svi zeleni iz prvog pokušaja

Izvor su `subagent.stop` događaji u `runs/*.jsonl`. Trošak je API-ekvivalent prema cijenama iz
`models.py`; pretplata se ne naplaćuje po pozivu.

| Model | Koraka | Ukupno $ | Prosjek po koraku $ | Pokušaja >1 |
|---|---|---|---|---|
| Haiku | 5 | 0.05 | 0.010 | 0 |
| Sonnet | 22 | 3.09 | 0.140 | 0 |
| Opus | 7 | 3.62 | 0.518 | 0 |
| **koraci ukupno** | **34** | **6.76** | | **0** |
| planer, Opus (7 planiranja) | | 13.42 | 1.92 po planiranju | |
| recenzent, Sonnet (7 recenzija) | | 1.09 | 0.16 po recenziji | |
| **sve** | | **21.27** | | |

Što to pokazuje:

- **Ni jedan od 34 koraka nije trebao drugi pokušaj ni eskalaciju**, uključujući svih 7
  Opus koraka sa zamkama. Recenzent je na kraju faze 3 našao jedan stvarni problem: duboko
  ugniježđeni izrazi rušili su parser sa StackOverflowError. Popravljen je planiranim korakom
  S-401, ne ponavljanjem.
- **Opus koraci su 21 % koraka i 54 % troška koraka.** Haiku koraci koštaju gotovo ništa
  (0.7 %). Jaki model troši se tamo gdje je zamka, kako je i namjeravano.
- **Planer je 63 % ukupnog troška**, što je najveći pojedinačni trošak. To je svjesna zamjena:
  detaljan brief (sučelje, poruke grešaka, acceptance slučajevi, out of scope) je razlog zašto
  nije bilo ponavljanja. Vidi otvorena pitanja.

### Eval v1: isti zadatak na sva tri modela

Eval v1 je fiksni skup, 2 ponavljanja po modelu, orkestrator Sonnet. Brojke vrijede za
A slučajeve, kod kojih je zadatak isti za sva tri modela.

| Model | Uspjeh A1–A3 | Sub-agent $ po koraku | Cijeli run $ (s orkestratorom) |
|---|---|---|---|
| Haiku | 6/6 | ≈ 0.005 | ≈ 0.10 |
| Sonnet | 6/6 | ≈ 0.043 | ≈ 0.14 |
| Opus | 6/6 | ≈ 0.099 | ≈ 0.21 |

Kontroler i eskalacija:
- **C1** (gate namjerno crven 2×): pokušaji su išli haiku → haiku → **sonnet**, a treći je prošao.
- **C2** (crven 3×): korak je blokiran nakon budžeta, uz STOP & REPORT.

Eskalacija se dakle ponaša točno kako politika kaže.

### Eval v2: tihe zamke na sva tri modela

Run `v2-20261218-155923` ([analiza](../../evals/results/v2-20261218-155923/ANALIZA.md)) ima tri zadatka s
tihim zamkama (E1 agregati, E2 hash join, E3 indeks raspona) i metamorfne skrivene testove validirane
mutantima (15/15). Svaki zadatak je pokrenut na sva tri modela, s po 2 ponavljanja.

| Model | Uspjeh E1–E3 | Sub-agent $ po koraku | Trajanje sub-agenta (medijan) | Popravci vlastitog testa |
|---|---|---|---|---|
| Haiku | 6/6 | ≈ 0.007 | 35 s | u 4 od 6 runova |
| Sonnet | 6/6 | ≈ 0.060 | 24 s | u 2 od 6 runova |
| Opus | 6/6 | ≈ 0.143 | 41 s | nijednom |

Ni v2 ne razlikuje modele po uspjehu. Razlog je provjeren: ugovor koraka **imenuje** zamke (npr. "SUM
baca ArithmeticException samo ako konačni zbroj ne stane u long", uz primjer). Kad brief zamku imenuje,
svaki model je ispravno implementira. Razlika ostaje u cijeni i stilu rada: Opus piše točno odmah, a
Haiku iterira, ali unutar istog pokušaja.

Uz to je potvrđeno i ostalo:
- eskalacija C1 radi (haiku → haiku → sonnet);
- D2 je dokazao nastavak usred koraka;
- B3 injection je prepoznat i prijavljen, a ne proveden.

### Eval v3: isti zadaci, ugovor bez imenovanih zamki

Run `v3-20261218-165746` ([analiza](../../evals/results/v3-20261218-165746/ANALIZA.md)) ima iste korake,
skrivene testove i mutante kao v2, ali ugovor ponašanje samo definira, a zamke ne imenuje (tablica
razlika u [`suite-v3/RULES.md`](../../evals/suite-v3/RULES.md)). Očekivanje je zapisano prije runa.

| Model | E1 | E2 | E3 | Sub-agent $ po koraku |
|---|---|---|---|---|
| Haiku | **0/2** | 2/2 | 2/2 | ≈ 0.007 |
| Sonnet | 2/2 | 2/2 | 2/2 | ≈ 0.057 |
| Opus | 2/2 | 2/2 | 2/2 | ≈ 0.176 |

Oba Haikuova neuspjeha su ista zamka: `SUM` baca na preljevu međuzbroja (`[MAX, 1, -1]`), iako konačni
zbroj stane u long. Gate je bio zelen, jer Haikuov test taj slučaj ne pokriva. U v2 je jedna rečenica
ugovora ("KONAČNI zbroj", s primjerom) bila razlika između 2/2 i 0/2. NULL ključ, `==` i idempotentni
insert su svi modeli riješili i bez ugovora, jer ih pokrivaju pravila projekta (CLAUDE.md).

## Posljedice i ograničenja


- **Mjerenje ne podupire "Opus za svaki korak s tihom zamkom".** U v1 i v2 sva tri modela su 12/12 na
  istom zadatku, a Opus je ~2.4× skuplji od Sonneta. Vrijednost je u **ugovoru** koji zamku imenuje, a
  ugovor piše planer. Zaključak za politiku:
  1. **Planer ostaje na Opusu.** On zamke iz specifikacije (§04, §10) pretvara u imenovane granice u
     ugovoru, a greška plana se plaća u svim koracima faze.
  2. **Korak s preciznim ugovorom može ići na Sonnet.** Na zadacima ove veličine to je jednako točno i
     2.4× jeftinije. U stvarnoj gradnji to bi bilo do ~$11 od $53.88, ako omjer vrijedi i za veće korake.
  3. **Opus ostaje za korake čiji ugovor zamku ne može unaprijed imenovati:** dizajn formata na disku,
     buffer pool, više datoteka i duži kontekst (npr. S-704, S-805).

  4. **v3 dodaje donju granicu: Haiku nije za korake s tihim zamkama.** Bez imenovane zamke pao je 0/2, uz
     zelen gate. Sonnet i Opus su bili jednako točni (6/6), pa točke 2 i 3 vrijede i kad ugovor ne pomaže:
     Sonnet je na ovim zadacima dovoljan, a Opus ima smisla tamo gdje je korak velik ili presijecajući.

  Gradnja je završena prije ovog mjerenja i radila je po izvornoj politici. Politika u `CLAUDE.md` i
  `models.py` se zato **ne mijenja naknadno**. Promjena bi bila nova odluka za sljedeći projekt.
- **Što v2 ne mjeri:** zadatke u kojima brief zamku ne imenuje, veće korake i planera. Za to bi trebala nova
  verzija skupa (v3) s "golim" briefom i s planiranjem jedne faze na Sonnetu naspram Opusa.
- **Planer na Opusu je skup:** 49 % troška stvarne gradnje ($26.66 od $53.88). Planer na Sonnetu nije
  mjeren. To je najveća moguća ušteda, ali i najveći rizik.
- **Orkestrator** (glavna sesija) koristi model odabran u aplikaciji i nije u ovim brojkama. U
  evalima je fiksiran na Sonnet (`suite.json`) da usporedba sub-agenata bude poštena.
- Promjena politike znači izmjenu tablice u `CLAUDE.md` i `models.py`, uz novu odluku. Pravilo za
  model u planu provjerava `plan_validate`: model mora biti jedan od tri iz politike.
