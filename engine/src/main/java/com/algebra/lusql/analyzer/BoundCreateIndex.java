package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.IndexDef;
import java.util.Objects;

/** CREATE INDEX: definicija je provjerena prema Catalogu (tablica, stupac, jedinstveno ime). */
public record BoundCreateIndex(IndexDef def) implements BoundStatement {
    public BoundCreateIndex {
        Objects.requireNonNull(def, "def");
    }
}
