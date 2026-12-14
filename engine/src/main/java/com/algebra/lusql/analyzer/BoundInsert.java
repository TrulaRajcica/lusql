package com.algebra.lusql.analyzer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * INSERT: svaki red ima punu arity tablice u redoslijedu stupaca sheme (izostavljeni stupci =
 * null). Konstruktor radi duboku kopiju (clone svakog niza) u nepromjenjivu listu.
 */
public record BoundInsert(String table, List<Object[]> rows) implements BoundStatement {
    public BoundInsert {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(rows, "rows");
        List<Object[]> copy = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            Objects.requireNonNull(row, "row");
            copy.add(row.clone());
        }
        rows = List.copyOf(copy);
    }
}
