package com.algebra.lusql.parser;

import java.util.Objects;

public record AlterTableAddColumnStmt(String table, ColumnDef column) implements Statement {
    public AlterTableAddColumnStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        Objects.requireNonNull(column, "column");
    }
}
