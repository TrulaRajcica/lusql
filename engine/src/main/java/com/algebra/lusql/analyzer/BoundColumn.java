package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;
import java.util.Objects;

/** Referenca na stupac razriješena na poziciju; u fazi 4 tableIndex je uvijek 0. */
public record BoundColumn(int tableIndex, int columnIndex, Type type) implements BoundExpr {
    public BoundColumn {
        Objects.requireNonNull(type, "type");
    }
}
