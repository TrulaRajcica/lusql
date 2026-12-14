package com.algebra.lusql.catalog;

import java.util.Objects;

/** Nepromjenjivi opis jednog stupca. Ime se čuva točno kako je zadano. */
public record Column(String name, Type type, boolean nullable) {
    public Column {
        Objects.requireNonNull(name);
        Objects.requireNonNull(type);
        if (name.isBlank()) {
            throw new IllegalArgumentException("blank column name");
        }
    }
}
