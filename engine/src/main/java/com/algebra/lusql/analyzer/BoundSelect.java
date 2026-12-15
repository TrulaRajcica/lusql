package com.algebra.lusql.analyzer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * SELECT nad jednim ili više izvora. Kanonski red je konkatenacija redova izvora u FROM
 * redoslijedu (izvor 0 = table, izvor i = joins[i - 1]); projection[i] je pozicija u tom redu,
 * columnNames[i] ime stupca bez kvalifikatora. projection se klonira, joins i columnNames su
 * nepromjenjive kopije. where == null znači svi redovi.
 */
public record BoundSelect(String table, List<BoundJoin> joins, int[] projection, List<String> columnNames,
        BoundExpr where) implements BoundStatement {
    public BoundSelect {
        Objects.requireNonNull(table, "table");
        joins = List.copyOf(joins);
        Objects.requireNonNull(projection, "projection");
        columnNames = List.copyOf(columnNames);
        if (projection.length != columnNames.size()) {
            throw new IllegalArgumentException("projection and columnNames must have the same length: "
                    + projection.length + " vs " + columnNames.size());
        }
        projection = projection.clone();
    }

    /** SELECT bez joinova. */
    public BoundSelect(String table, int[] projection, List<String> columnNames, BoundExpr where) {
        this(table, List.of(), projection, columnNames, where);
    }

    /** Imena tablica izvora redom: FROM tablica pa tablice JOIN-ova. */
    public List<String> tables() {
        List<String> out = new ArrayList<>(1 + joins.size());
        out.add(table);
        for (BoundJoin j : joins) {
            out.add(j.table());
        }
        return List.copyOf(out);
    }
}
