package com.algebra.lusql.parser;

/** Sintaksna (ili prevedena leksička) greška s pozicijom; isti format poruke kao LexException. */
public final class ParseException extends RuntimeException {
    private final String reason;
    private final int line;
    private final int column;

    public ParseException(String reason, int line, int column) {
        super("parse error at line " + line + ", column " + column + ": " + reason);
        this.reason = reason;
        this.line = line;
        this.column = column;
    }

    public String reason() {
        return reason;
    }

    public int line() {
        return line;
    }

    public int column() {
        return column;
    }
}
