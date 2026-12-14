package com.algebra.lusql.parser;

import com.algebra.lusql.catalog.Type;

public record Literal(Object value, Type type) implements Expr {
    public static final Literal NULL = new Literal(null, null);

    public Literal {
        if ((value == null) != (type == null)) {
            throw new IllegalArgumentException("literal: value i type moraju biti oba null ili oba non-null");
        }
        if (type != null && !type.accepts(value)) {
            throw new IllegalArgumentException("vrijednost " + value + " ne odgovara tipu " + type);
        }
    }
}
