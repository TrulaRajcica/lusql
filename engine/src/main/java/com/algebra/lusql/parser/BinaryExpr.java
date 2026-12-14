package com.algebra.lusql.parser;

import java.util.Objects;

public record BinaryExpr(BinaryOp op, Expr left, Expr right) implements Expr {
    public BinaryExpr {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
    }
}
