package com.algebra.lusql.parser;

import com.algebra.lusql.catalog.IndexKind;
import java.util.Objects;

/** CREATE INDEX name ON table(column) USING HASH|BTREE. */
public record CreateIndexStmt(String name, String table, String column, IndexKind kind) implements Statement {
    public CreateIndexStmt {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(column, "column");
        Objects.requireNonNull(kind, "kind");
        if (name.isBlank()) {
            throw new IllegalArgumentException("ime indeksa je prazno");
        }
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        if (column.isBlank()) {
            throw new IllegalArgumentException("ime stupca je prazno");
        }
    }
}
