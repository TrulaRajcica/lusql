package com.algebra.lusql.parser;

import java.util.Objects;

/** negated == true znači IS NOT NULL. */
public record IsNullExpr(Expr operand, boolean negated) implements Expr {
    public IsNullExpr {
        Objects.requireNonNull(operand, "operand");
    }
}
