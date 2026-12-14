package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import java.util.Objects;

/** IS NULL (negated == false) ili IS NOT NULL (negated == true); nikad UNKNOWN. */
public record BoundIsNull(BoundExpr operand, boolean negated) implements BoundExpr {
    public BoundIsNull {
        Objects.requireNonNull(operand, "operand");
    }

    @Override
    public Type type() {
        return Type.BOOLEAN;
    }
}
