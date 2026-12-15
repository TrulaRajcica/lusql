package com.algebra.lusql.parser;

import java.util.List;
import java.util.Objects;

public record SelectStmt(
        boolean selectAll, List<ColumnRef> columns, String table, String alias, List<JoinClause> joins, Expr where)
        implements Statement {
    public SelectStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        if (alias != null && alias.isBlank()) {
            throw new IllegalArgumentException("alias je prazan");
        }
        columns = List.copyOf(columns);
        joins = List.copyOf(joins);
        if (selectAll != columns.isEmpty()) {
            throw new IllegalArgumentException("selectAll mora vrijediti točno kad je popis stupaca prazan");
        }
    }

    public SelectStmt(boolean selectAll, List<ColumnRef> columns, String table, Expr where) {
        this(selectAll, columns, table, null, List.of(), where);
    }
}
