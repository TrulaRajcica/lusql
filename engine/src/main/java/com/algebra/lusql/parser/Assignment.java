package com.algebra.lusql.parser;

import java.util.Objects;

public record Assignment(String column, Literal value) {
    public Assignment {
        Objects.requireNonNull(column, "column");
        if (column.isBlank()) {
            throw new IllegalArgumentException("ime stupca je prazno");
        }
        Objects.requireNonNull(value, "value");
    }
}
