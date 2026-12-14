package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import java.util.Objects;

/** Logička negacija (NOT UNKNOWN = UNKNOWN). */
public record BoundNot(BoundExpr operand) implements BoundExpr {
    public BoundNot {
        Objects.requireNonNull(operand, "operand");
    }

    @Override
    public Type type() {
        return Type.BOOLEAN;
    }
}
