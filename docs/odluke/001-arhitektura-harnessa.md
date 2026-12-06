# 001 — Arhitektura harnessa i izbor jezika

- **Datum:** 2026-12-06
- **Status:** prihvaćeno

## Kontekst

Projekt ima dvije isporuke: SQL engine (ocjena 2–5) i izvršni agent harness (100 bodova),
koji može oboriti ocjenu enginea za jednu ili dvije ocjene. Rubrika (spec §12, Part B) boduje
pokretljivi kontroler s eksplicitnim stanjem, budžetima, alatima sa shemama, MCP-om,
ljudskim odobrenjima, trajnom memorijom, evaluacijama i traceovima.
Prozni plan ili zbirka transkripata ne zadovoljava taj dio.

## Odluke

### 1. Engine u Javi 21

Kao u referentnoj implementaciji (spec §01):
- statički tipovi hvataju greške sheme i tipova pri kompajliranju
- standardna biblioteka (kolekcije, `java.nio`) pokriva sve bez vanjskih ovisnosti
- Gradle + JUnit 5 se izravno uklapaju u green gate harnessa

### 2. Harness kao vlastiti kontroler u Pythonu na službenom Anthropic SDK-u

Petlju (model → alat → opažanje) pišemo sami i zovemo Messages API preko paketa `anthropic`.

**Razmotrene alternative:**

| Alternativa | Zašto odbačena |
|---|---|
| Claude Code chat + ručni PLAN/LOG | Nema pokretljivog kontrolera; rubrika to ograničava na najviše 29 bodova za Part B. |
| Claude Agent SDK (Claude Code kao biblioteka) | Petlju i kontekst vodi SDK, ne mi, pa su budžeti, retry klase i stanje teže dokazivi. Ugrađeni Bash je "pokreni bilo što", što rubrika izričito kažnjava. |
| Managed Agents (Anthropic hostira petlju) | Kontroler i stanje nisu u našem kodu ni repozitoriju, a ocjenjuje se upravo njihova izvedba. |
| Okvir tipa LangChain | Dodatna apstrakcija bez koristi za ocjenu; skriva petlju koju moramo pokazati. |

**Posljedice:**
- svaki alat ima našu JSON shemu, validaciju i strukturirani rezultat (least privilege, nema "run anything")
- budžeti (pokušaji, vrijeme, cijena) i klasifikacija grešaka (retriable/fatal) žive u našem kodu i imaju testove
- više koda za napisati, ali je svaki bodovani dio vidljiv i testabilan

### 3. Python za harness, a ne Java

Harness i engine namjerno su u različitim jezicima. Harness pokreće Gradle kao vanjski proces
i ne dijeli kod s engineom, pa je granica čista. Python ima službeni SDK, brz je za pisanje
kontrolne logike, a pytest pokriva testove harnessa.

### 4. Modeli po težini koraka

Haiku 5.5 / Sonnet 5.5 / Opus 5.5 prema tablici u `CLAUDE.md`. Eskalacija na jači model
nakon neuspjelog pokušaja bilježi se u LOG. Politiku ćemo kasnije potkrijepiti malom
kontroliranom usporedbom (rubrika: Model selection and routing).

## Granica doprinosa

Harness je napisan uz pomoć AI asistenta (Claude Code) prema zahtjevima iz specifikacije.
Engine gradi isključivo harness; dokaz su PLAN.md, LOG.md i traceovi u `runs/`.
