package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import java.util.Objects;

/** Usporedba (=, <>, <, <=, >, >=); rezultat je BOOLEAN (ili UNKNOWN pri izvršavanju). */
public record BoundComparison(BinaryOp op, BoundExpr left, BoundExpr right) implements BoundExpr {
    public BoundComparison {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (!op.isComparison()) {
            throw new IllegalArgumentException("not a comparison operator: " + op);
        }
    }

    @Override
    public Type type() {
        return Type.BOOLEAN;
    }
}
