package com.algebra.lusql.engine;

/** Jedina vrsta iznimke kojom Engine prijavljuje SQL greške (parse, analiza, katalog, storage). */
public final class SqlException extends RuntimeException {

    public SqlException(String message, Throwable cause) {
        super(message, cause);
    }
}
