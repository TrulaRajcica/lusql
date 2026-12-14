package com.algebra.lusql.lexer;

import java.util.Objects;

public record Token(TokenType type, String text, int line, int column) {
    public Token {
        Objects.requireNonNull(type);
        Objects.requireNonNull(text);
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("line and column must be >= 1");
        }
    }

    public boolean isKeyword(String keyword) {
        return type == TokenType.KEYWORD && text.equals(keyword);
    }
}
