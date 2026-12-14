package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;

/** Konstanta; isti invarijant kao parser.Literal. */
public record BoundLiteral(Object value, Type type) implements BoundExpr {
    public static final BoundLiteral NULL = new BoundLiteral(null, null);

    public BoundLiteral {
        if ((value == null) != (type == null)) {
            throw new IllegalArgumentException("literal: value i type moraju biti oba null ili oba non-null");
        }
        if (type != null && !type.accepts(value)) {
            throw new IllegalArgumentException("vrijednost " + value + " ne odgovara tipu " + type);
        }
    }
}
