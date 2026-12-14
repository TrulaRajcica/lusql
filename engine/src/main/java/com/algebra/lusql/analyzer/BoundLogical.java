package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import java.util.Objects;

/** AND / OR nad trovrijednosnom logikom. */
public record BoundLogical(BinaryOp op, BoundExpr left, BoundExpr right) implements BoundExpr {
    public BoundLogical {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        if (op != BinaryOp.AND && op != BinaryOp.OR) {
            throw new IllegalArgumentException("not a logical operator: " + op);
        }
    }

    @Override
    public Type type() {
        return Type.BOOLEAN;
    }
}
