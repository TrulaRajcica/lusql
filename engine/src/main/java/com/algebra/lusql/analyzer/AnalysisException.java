package com.algebra.lusql.analyzer;

/** Semantička greška otkrivena prije izvršavanja (nepoznat stupac, neslaganje tipova...). */
public final class AnalysisException extends RuntimeException {
    public AnalysisException(String message) {
        super(message);
    }
}
