package com.algebra.lusql.lexer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class Lexer {
    private Lexer() {}

    public static final Set<String> KEYWORDS = Set.of(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET",
            "DELETE", "CREATE", "TABLE", "DROP", "ALTER", "ADD", "COLUMN", "IF",
            "EXISTS", "AND", "OR", "NOT", "IS", "NULL",
            "JOIN", "ON", "INNER", "LEFT", "RIGHT", "FULL", "OUTER", "CROSS");

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isIdentStart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || isDigit(c);
    }

    public static List<Token> tokenize(String sql) {
        Objects.requireNonNull(sql);
        List<Token> out = new ArrayList<>();
        int n = sql.length();
        int i = 0;
        int line = 1;
        int col = 1;
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\n') {
                line++;
                col = 1;
                i++;
                continue;
            }
            if (c == ' ' || c == '\t' || c == '\r') {
                col++;
                i++;
                continue;
            }
            if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                while (i < n && sql.charAt(i) != '\n') {
                    i++;
                    col++;
                }
                continue;
            }
            int startLine = line;
            int startCol = col;
            if (isIdentStart(c)) {
                int j = i;
                while (j < n && isIdentPart(sql.charAt(j))) {
                    j++;
                }
                String word = sql.substring(i, j);
                String up = word.toUpperCase(Locale.ROOT);
                if (KEYWORDS.contains(up)) {
                    out.add(new Token(TokenType.KEYWORD, up, startLine, startCol));
                } else if (up.equals("TRUE") || up.equals("FALSE")) {
                    out.add(new Token(TokenType.BOOLEAN_LITERAL, up, startLine, startCol));
                } else {
                    out.add(new Token(TokenType.IDENTIFIER, word, startLine, startCol));
                }
                col += j - i;
                i = j;
                continue;
            }
            if (isDigit(c) || (c == '-' && i + 1 < n && isDigit(sql.charAt(i + 1)))) {
                int j = i;
                if (c == '-') {
                    j++;
                }
                while (j < n && isDigit(sql.charAt(j))) {
                    j++;
                }
                if (j < n && isIdentStart(sql.charAt(j))) {
                    int k = j;
                    while (k < n && isIdentPart(sql.charAt(k))) {
                        k++;
                    }
                    throw new LexException("invalid number: " + sql.substring(i, k), startLine, startCol);
                }
                String text = sql.substring(i, j);
                try {
                    Long.parseLong(text);
                } catch (NumberFormatException e) {
                    throw new LexException("integer literal out of range: " + text, startLine, startCol);
                }
                out.add(new Token(TokenType.INTEGER_LITERAL, text, startLine, startCol));
                col += j - i;
                i = j;
                continue;
            }
            if (c == '\'') {
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                int l = line;
                int cc = col + 1;
                boolean closed = false;
                while (j < n) {
                    char d = sql.charAt(j);
                    if (d == '\'') {
                        if (j + 1 < n && sql.charAt(j + 1) == '\'') {
                            sb.append('\'');
                            j += 2;
                            cc += 2;
                            continue;
                        }
                        j++;
                        cc++;
                        closed = true;
                        break;
                    }
                    sb.append(d);
                    j++;
                    if (d == '\n') {
                        l++;
                        cc = 1;
                    } else {
                        cc++;
                    }
                }
                if (!closed) {
                    throw new LexException("unterminated string literal", startLine, startCol);
                }
                out.add(new Token(TokenType.STRING_LITERAL, sb.toString(), startLine, startCol));
                i = j;
                line = l;
                col = cc;
                continue;
            }
            TokenType type;
            String text;
            char next = i + 1 < n ? sql.charAt(i + 1) : '\0';
            switch (c) {
                case '=' -> { type = TokenType.EQ; text = "="; }
                case '<' -> {
                    if (next == '=') { type = TokenType.LE; text = "<="; }
                    else if (next == '>') { type = TokenType.NE; text = "<>"; }
                    else { type = TokenType.LT; text = "<"; }
                }
                case '>' -> {
                    if (next == '=') { type = TokenType.GE; text = ">="; }
                    else { type = TokenType.GT; text = ">"; }
                }
                case '(' -> { type = TokenType.LPAREN; text = "("; }
                case ')' -> { type = TokenType.RPAREN; text = ")"; }
                case ',' -> { type = TokenType.COMMA; text = ","; }
                case ';' -> { type = TokenType.SEMICOLON; text = ";"; }
                case '*' -> { type = TokenType.STAR; text = "*"; }
                case '.' -> { type = TokenType.DOT; text = "."; }
                default -> throw new LexException("unexpected character: '" + c + "'", startLine, startCol);
            }
            out.add(new Token(type, text, startLine, startCol));
            i += text.length();
            col += text.length();
        }
        out.add(new Token(TokenType.EOF, "", line, col));
        return List.copyOf(out);
    }
}
