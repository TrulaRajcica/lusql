package com.algebra.lusql.catalog;

/**
 * Odredište trajne sheme. Poziva se nakon svake uspješne promjene Cataloga u DDL-u, a PRIJE
 * promjene pohrane redova (catalog first): shema na disku uvijek prva saznaje za novu tablicu
 * i prva zaboravlja obrisanu.
 */
@FunctionalInterface
public interface CatalogSink {

    /** Trajno sprema trenutno stanje Cataloga. */
    void save(Catalog catalog);

    /** Sink koji ništa ne sprema (baza samo u memoriji). */
    CatalogSink NONE = c -> { };
}
