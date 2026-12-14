package com.algebra.lusql.parser;

import java.util.Objects;

public record ColumnRef(String table, String name) implements Expr {
    public ColumnRef {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("ime stupca je prazno");
        }
        if (table != null && table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
    }
}
