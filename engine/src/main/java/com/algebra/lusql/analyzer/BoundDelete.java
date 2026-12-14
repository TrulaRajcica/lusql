package com.algebra.lusql.analyzer;

import java.util.Objects;

/** DELETE; where == null znači svi redovi. */
public record BoundDelete(String table, BoundExpr where) implements BoundStatement {
    public BoundDelete {
        Objects.requireNonNull(table, "table");
    }
}
