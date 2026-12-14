package com.algebra.lusql.parser;

import java.util.Objects;

public record DeleteStmt(String table, Expr where) implements Statement {
    public DeleteStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
    }
}
