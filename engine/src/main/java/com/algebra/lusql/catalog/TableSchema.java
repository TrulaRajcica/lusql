package com.algebra.lusql.catalog;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Nepromjenjiva shema tablice; redoslijed stupaca određuje poziciju (slot). */
public record TableSchema(String name, List<Column> columns) {
    public TableSchema {
        Objects.requireNonNull(name);
        Objects.requireNonNull(columns);
        if (name.isBlank()) {
            throw new CatalogException(CatalogException.Kind.INVALID_SCHEMA,
                    "invalid schema: blank table name");
        }
        if (columns.isEmpty()) {
            throw new CatalogException(CatalogException.Kind.INVALID_SCHEMA,
                    "invalid schema: table " + name + " has no columns");
        }
        List<Column> copy = List.copyOf(columns); // baca NPE za null element
        Set<String> seen = new HashSet<>();
        for (Column c : copy) {
            if (!seen.add(c.name())) {
                throw new CatalogException(CatalogException.Kind.DUPLICATE_COLUMN,
                        "duplicate column: " + c.name());
            }
        }
        columns = copy;
    }

    public int indexOf(String column) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals(column)) {
                return i;
            }
        }
        throw new CatalogException(CatalogException.Kind.NO_SUCH_COLUMN,
                "no such column: " + column);
    }

    public boolean hasColumn(String column) {
        for (Column c : columns) {
            if (c.name().equals(column)) {
                return true;
            }
        }
        return false;
    }

    public Column column(String column) {
        return columns.get(indexOf(column));
    }

    /** Vraća novu shemu s dodanim stupcem na kraju; this se ne mijenja. */
    public TableSchema withColumn(Column column) {
        Objects.requireNonNull(column);
        List<Column> extended = new java.util.ArrayList<>(columns);
        extended.add(column);
        return new TableSchema(name, extended);
    }

    public int arity() {
        return columns.size();
    }

    public List<String> columnNames() {
        return columns.stream().map(Column::name).toList();
    }
}
