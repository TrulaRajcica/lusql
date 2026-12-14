package com.algebra.lusql.analyzer;

import java.util.Objects;

/**
 * UPDATE: columns[i] je indeks stupca u shemi, values[i] njegova nova vrijednost (smije biti
 * null). Nizovi su iste duljine i kloniraju se. where == null znači svi redovi.
 */
public record BoundUpdate(String table, int[] columns, Object[] values, BoundExpr where)
        implements BoundStatement {
    public BoundUpdate {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(columns, "columns");
        Objects.requireNonNull(values, "values");
        if (columns.length != values.length) {
            throw new IllegalArgumentException("columns and values must have the same length: "
                    + columns.length + " vs " + values.length);
        }
        columns = columns.clone();
        values = values.clone();
    }
}
