package com.algebra.lusql.catalog;

import java.util.Objects;

/**
 * Trovrijednosna (Kleeneova) logika: TRUE, FALSE, UNKNOWN. UNKNOWN je rezultat svake
 * usporedbe s NULL-om. Red prolazi filtar samo na točno TRUE ({@link #isTrue()}).
 */
public enum Bool3 {
    TRUE,
    FALSE,
    UNKNOWN;

    public static Bool3 of(boolean b) {
        return b ? TRUE : FALSE;
    }

    /** null -> UNKNOWN. */
    public static Bool3 ofNullable(Boolean b) {
        if (b == null) {
            return UNKNOWN;
        }
        return of(b.booleanValue());
    }

    /** TRUE <-> FALSE, UNKNOWN -> UNKNOWN. */
    public Bool3 not() {
        return switch (this) {
            case TRUE -> FALSE;
            case FALSE -> TRUE;
            case UNKNOWN -> UNKNOWN;
        };
    }

    /** FALSE ako je bilo koji FALSE, TRUE samo ako su oba TRUE, inače UNKNOWN. */
    public Bool3 and(Bool3 other) {
        Objects.requireNonNull(other, "other");
        if (this == FALSE || other == FALSE) {
            return FALSE;
        }
        if (this == TRUE && other == TRUE) {
            return TRUE;
        }
        return UNKNOWN;
    }

    /** TRUE ako je bilo koji TRUE, FALSE samo ako su oba FALSE, inače UNKNOWN. */
    public Bool3 or(Bool3 other) {
        Objects.requireNonNull(other, "other");
        if (this == TRUE || other == TRUE) {
            return TRUE;
        }
        if (this == FALSE && other == FALSE) {
            return FALSE;
        }
        return UNKNOWN;
    }

    /** true samo za TRUE (UNKNOWN ne prolazi filtar). */
    public boolean isTrue() {
        return this == TRUE;
    }

    /** TRUE -> Boolean.TRUE, FALSE -> Boolean.FALSE, UNKNOWN -> null. */
    public Boolean toBoolean() {
        return switch (this) {
            case TRUE -> Boolean.TRUE;
            case FALSE -> Boolean.FALSE;
            case UNKNOWN -> null;
        };
    }
}
