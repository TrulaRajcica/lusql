package com.algebra.lusql.executor;

/**
 * Volcano pull operator. next() vraća novi niz koji pozivatelj smije mijenjati, ili null kad je iscrpljen.
 * next() prije open() ili nakon close() baca IllegalStateException; open() nakon close() počinje ispočetka.
 * label() i children() opisuju stablo plana (ne utječu na izvršavanje).
 */
public interface Operator {

    void open();

    Object[] next();

    void close();

    /** Kratki opis čvora plana. */
    default String label() {
        return getClass().getSimpleName();
    }

    /** Djeca čvora plana slijeva nadesno; list nema djece. */
    default java.util.List<Operator> children() {
        return java.util.List.of();
    }
}
