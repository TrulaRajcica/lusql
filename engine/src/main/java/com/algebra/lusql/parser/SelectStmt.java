package com.algebra.lusql.parser;

import java.util.List;
import java.util.Objects;

public record SelectStmt(boolean selectAll, List<ColumnRef> columns, String table, Expr where)
        implements Statement {
    public SelectStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        columns = List.copyOf(columns);
        if (selectAll != columns.isEmpty()) {
            throw new IllegalArgumentException("selectAll mora vrijediti točno kad je popis stupaca prazan");
        }
    }
}
