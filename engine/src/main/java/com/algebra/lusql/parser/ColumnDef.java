package com.algebra.lusql.parser;

import com.algebra.lusql.catalog.Type;
import java.util.Objects;

public record ColumnDef(String name, Type type, boolean nullable) {
    public ColumnDef {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("ime stupca je prazno");
        }
        Objects.requireNonNull(type, "type");
    }
}
