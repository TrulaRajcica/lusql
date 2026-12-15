package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import java.util.Objects;

/**
 * Referenca na stupac razriješena na poziciju. tableIndex je indeks izvora u FROM redoslijedu
 * (0 = FROM tablica, i = i-ti JOIN); columnIndex je pozicija u kanonskom spojenom redu
 * (offset izvora + indeks stupca u shemi). Za SELECT nad jednom tablicom i za UPDATE/DELETE
 * tableIndex je 0, a columnIndex indeks stupca sheme.
 */
public record BoundColumn(int tableIndex, int columnIndex, Type type) implements BoundExpr {
    public BoundColumn {
        Objects.requireNonNull(type, "type");
    }
}
