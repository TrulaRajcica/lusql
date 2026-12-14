package com.algebra.lusql.analyzer;

import java.util.List;
import java.util.Objects;

/**
 * SELECT nad jednom tablicom: projection[i] je indeks stupca sheme, columnNames[i] njegovo ime.
 * projection se klonira, columnNames je nepromjenjiva kopija. where == null znači svi redovi.
 */
public record BoundSelect(String table, int[] projection, List<String> columnNames, BoundExpr where)
        implements BoundStatement {
    public BoundSelect {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(projection, "projection");
        columnNames = List.copyOf(columnNames);
        if (projection.length != columnNames.size()) {
            throw new IllegalArgumentException("projection and columnNames must have the same length: "
                    + projection.length + " vs " + columnNames.size());
        }
        projection = projection.clone();
    }
}
