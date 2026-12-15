package com.algebra.lusql.storage;

/**
 * Red ne stane u jednu stranicu trajne pohrane. Baca se prije ikakvog zapisa.
 * Nasljeđuje IllegalArgumentException radi kompatibilnosti s postojećim ugovorom pohrane.
 */
public final class RowTooLargeException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public RowTooLargeException(String message) {
        super(message);
    }
}
