package com.algebra.lusql.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public record InsertStmt(String table, List<String> columns, List<List<Literal>> rows) implements Statement {
    public InsertStmt {
        Objects.requireNonNull(table, "table");
        if (table.isBlank()) {
            throw new IllegalArgumentException("ime tablice je prazno");
        }
        columns = List.copyOf(columns);
        for (String c : columns) {
            if (c.isBlank()) {
                throw new IllegalArgumentException("ime stupca je prazno");
            }
        }
        List<List<Literal>> copy = new ArrayList<>();
        for (List<Literal> row : List.copyOf(rows)) {
            List<Literal> r = List.copyOf(row);
            if (r.isEmpty()) {
                throw new IllegalArgumentException("red u INSERT-u je prazan");
            }
            copy.add(r);
        }
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("INSERT traži barem jedan red");
        }
        rows = List.copyOf(copy);
    }
}
