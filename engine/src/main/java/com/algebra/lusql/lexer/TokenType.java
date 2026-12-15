package com.algebra.lusql.lexer;

public enum TokenType {
    KEYWORD, IDENTIFIER, INTEGER_LITERAL, STRING_LITERAL, BOOLEAN_LITERAL,
    EQ, NE, LT, LE, GT, GE,
    LPAREN, RPAREN, COMMA, SEMICOLON, STAR, DOT,
    EOF
}
