package com.algebra.lusql.catalog;

/**
 * Zatvoren skup SQL tipova. Svaki tip ima Java carrier; NULL je dopušten za svaki tip
 * (nullability provjerava Column i kasniji slojevi). Nema implicitne koercije.
 */
public enum Type {
    INTEGER,
    BIGINT,
    TEXT,
    BOOLEAN;

    /** Java klasa u kojoj se vrijednost ovog tipa čuva. */
    public Class<?> carrier() {
        return switch (this) {
            case INTEGER, BIGINT -> Long.class;
            case TEXT -> String.class;
            case BOOLEAN -> Boolean.class;
        };
    }

    /** Je li vrijednost prihvatljiva za ovaj tip; null je uvijek prihvatljiv. */
    public boolean accepts(Object value) {
        if (value == null) {
            return true;
        }
        return carrier().isInstance(value);
    }
}
