package com.algebra.lusql.parser;

import java.util.Objects;

/** Jedna klauzula [INNER] JOIN table [alias] ON on. */
public record JoinClause(String table, String alias, Expr on) {
    public JoinClause {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        if (alias != null && alias.isBlank()) {
            throw new IllegalArgumentException("alias je prazan");
        }
        Objects.requireNonNull(on, "on");
    }
}
