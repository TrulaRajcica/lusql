package com.algebra.lusql.executor;

/**
 * Volcano pull operator. next() vraća novi niz koji pozivatelj smije mijenjati, ili null kad je iscrpljen.
 * next() prije open() ili nakon close() baca IllegalStateException; open() nakon close() počinje ispočetka.
 */
public interface Operator {

    void open();

    Object[] next();

    void close();
}
