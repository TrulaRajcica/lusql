package com.algebra.lusql.catalog;

/** Jedinstvena iznimka cataloga; vrsta greške je u {@link Kind}. */
public final class CatalogException extends RuntimeException {

    public enum Kind {
        TABLE_EXISTS,
        NO_SUCH_TABLE,
        DUPLICATE_COLUMN,
        NO_SUCH_COLUMN,
        INVALID_SCHEMA,
        INDEX_EXISTS,
        NO_SUCH_INDEX
    }

    private final Kind kind;

    public CatalogException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
