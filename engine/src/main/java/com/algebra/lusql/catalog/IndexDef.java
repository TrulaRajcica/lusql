package com.algebra.lusql.catalog;

import java.util.Objects;

/**
 * Definicija indeksa (metapodatak u Catalogu): ime (globalno, case-sensitive), tablica,
 * stupac (po imenu, nikad po poziciji) i vrsta.
 */
public record IndexDef(String name, String table, String column, IndexKind kind) {
    public IndexDef {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(column, "column");
        Objects.requireNonNull(kind, "kind");
        if (name.isBlank()) {
            throw new IllegalArgumentException("blank index name");
        }
        if (table.isBlank()) {
            throw new IllegalArgumentException("blank table name");
        }
        if (column.isBlank()) {
            throw new IllegalArgumentException("blank column name");
        }
    }
}
