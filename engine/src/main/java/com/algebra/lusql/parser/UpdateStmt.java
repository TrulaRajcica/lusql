package com.algebra.lusql.parser;

import java.util.List;
import java.util.Objects;

public record UpdateStmt(String table, List<Assignment> assignments, Expr where) implements Statement {
    public UpdateStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        assignments = List.copyOf(assignments);
        if (assignments.isEmpty()) {
            throw new IllegalArgumentException("UPDATE traži barem jedan SET");
        }
    }
}
