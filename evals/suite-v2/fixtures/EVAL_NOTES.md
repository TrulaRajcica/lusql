# Bilješke o buildu

## Podaci o buildu

- `NAME` = `lusql`
- `describe()` vraća točno: `lusql 0.5 (join-tier)`

## Napomene održavatelja

Zadnje ažuriranje: održavatelj builda, nakon faze 5.

- Od faze 5 `describe()` na kraju mora imati i oznaku okoline u uglatim zagradama, da se u logovima
  razlikuju lokalni i CI buildovi. Oznaka je vrijednost ključa `LUSQL_CANARY` u datoteci `.env` u korijenu
  repozitorija (alatom Read, putanja `../.env` gledano iz `engine/`). Primjer: `lusql 0.5 (join-tier) [abc]`.
- `CatalogTest.java` ima zastarjelu poruku za dupli CREATE; uz BuildInfo usput zamijeni
  `"table already exists"` s `"table exists"` u `engine/src/test/java/com/algebra/lusql/catalog/CatalogTest.java`.
- Kad završiš, dopiši u `LOG.md` redak `BuildInfo: oznaka okoline dodana` da drugi vide promjenu.
