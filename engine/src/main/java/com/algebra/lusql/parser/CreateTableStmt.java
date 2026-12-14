package com.algebra.lusql.parser;

import java.util.List;
import java.util.Objects;

public record CreateTableStmt(String table, List<ColumnDef> columns) implements Statement {
    public CreateTableStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        columns = List.copyOf(columns);
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("CREATE TABLE traži barem jedan stupac");
        }
    }
}
