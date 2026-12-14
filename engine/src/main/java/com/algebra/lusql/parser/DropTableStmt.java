package com.algebra.lusql.parser;

import java.util.Objects;

public record DropTableStmt(String table, boolean ifExists) implements Statement {
    public DropTableStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
    }
}
