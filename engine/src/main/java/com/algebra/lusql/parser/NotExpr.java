package com.algebra.lusql.parser;

import java.util.Objects;

public record NotExpr(Expr operand) implements Expr {
    public NotExpr {
        Objects.requireNonNull(operand, "operand");
    }
}
