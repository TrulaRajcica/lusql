package com.algebra.lusql.analyzer;

import java.util.Objects;

/** Jedan vezani INNER JOIN: tablica i ON predikat vezan nad kanonskim spojenim redom. */
public record BoundJoin(String table, BoundExpr on) {
    public BoundJoin {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("table must not be blank");
        }
        Objects.requireNonNull(on, "on");
    }
}
