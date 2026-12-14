package com.algebra.lusql.lexer;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class LexerTest {

    private static void assertTok(Token t, TokenType type, String text) {
        assertEquals(type, t.type());
        assertEquals(text, t.text());
    }

    private static Token one(String sql) {
        List<Token> l = Lexer.tokenize(sql);
        assertEquals(2, l.size());
        return l.get(0);
    }

    private static LexException fail(String sql) {
        return assertThrows(LexException.class, () -> Lexer.tokenize(sql));
    }

    @Test
    void fullStatement() {
        List<Token> t = Lexer.tokenize("SELECT name FROM users WHERE age >= 30;");
        TokenType[] types = {TokenType.KEYWORD, TokenType.IDENTIFIER, TokenType.KEYWORD, TokenType.IDENTIFIER,
            TokenType.KEYWORD, TokenType.IDENTIFIER, TokenType.GE, TokenType.INTEGER_LITERAL,
            TokenType.SEMICOLON, TokenType.EOF};
        String[] texts = {"SELECT", "name", "FROM", "users", "WHERE", "age", ">=", "30", ";", ""};
        assertEquals(10, t.size());
        for (int i = 0; i < 10; i++) {
            assertTok(t.get(i), types[i], texts[i]);
        }
    }

    @Test
    void caseFolding() {
        assertTok(one("select"), TokenType.KEYWORD, "SELECT");
        assertTok(one("SeLeCt"), TokenType.KEYWORD, "SELECT");
        assertTok(one("Users"), TokenType.IDENTIFIER, "Users");
        assertTrue(one("select").isKeyword("SELECT"));
        assertFalse(one("Users").isKeyword("Users"));
    }

    @Test
    void nonReserved() {
        for (String w : new String[] {"order", "count", "text", "integer", "varchar", "selector", "_x1"}) {
            assertTok(one(w), TokenType.IDENTIFIER, w);
        }
    }

    @Test
    void literals() {
        assertTok(one("42"), TokenType.INTEGER_LITERAL, "42");
        assertTok(one("-7"), TokenType.INTEGER_LITERAL, "-7");
        assertTok(one("9223372036854775807"), TokenType.INTEGER_LITERAL, "9223372036854775807");
        assertTok(one("-9223372036854775808"), TokenType.INTEGER_LITERAL, "-9223372036854775808");
        assertEquals("integer literal out of range: 9223372036854775808", fail("9223372036854775808").reason());
        assertTok(one("'it''s'"), TokenType.STRING_LITERAL, "it's");
        assertTok(one("''"), TokenType.STRING_LITERAL, "");
        assertTok(one("TRUE"), TokenType.BOOLEAN_LITERAL, "TRUE");
        assertTok(one("false"), TokenType.BOOLEAN_LITERAL, "FALSE");
        assertTok(one("null"), TokenType.KEYWORD, "NULL");
    }

    @Test
    void operators() {
        List<Token> t = Lexer.tokenize("= <> < <= > >=");
        TokenType[] e = {TokenType.EQ, TokenType.NE, TokenType.LT, TokenType.LE, TokenType.GT, TokenType.GE};
        for (int i = 0; i < e.length; i++) {
            assertEquals(e[i], t.get(i).type());
        }
        t = Lexer.tokenize("a<=b");
        assertEquals(TokenType.IDENTIFIER, t.get(0).type());
        assertEquals(TokenType.LE, t.get(1).type());
        assertEquals(TokenType.IDENTIFIER, t.get(2).type());
        t = Lexer.tokenize("< >");
        assertEquals(TokenType.LT, t.get(0).type());
        assertEquals(TokenType.GT, t.get(1).type());
        t = Lexer.tokenize("( ) , ; *");
        TokenType[] p = {TokenType.LPAREN, TokenType.RPAREN, TokenType.COMMA, TokenType.SEMICOLON, TokenType.STAR};
        for (int i = 0; i < p.length; i++) {
            assertEquals(p[i], t.get(i).type());
        }
    }

    @Test
    void positions() {
        List<Token> t = Lexer.tokenize("SELECT a\n  FROM t");
        Token from = t.get(2);
        assertEquals("FROM", from.text());
        assertEquals(2, from.line());
        assertEquals(3, from.column());
        Token eof = t.get(t.size() - 1);
        assertEquals(TokenType.EOF, eof.type());
        assertEquals(2, eof.line());
        assertEquals(9, eof.column());

        List<Token> empty = Lexer.tokenize("");
        assertEquals(1, empty.size());
        assertEquals(1, empty.get(0).line());
        assertEquals(1, empty.get(0).column());
        assertEquals(1, Lexer.tokenize("   ").size());
        assertEquals(3, Lexer.tokenize("ab").get(1).column());
    }

    @Test
    void comments() {
        List<Token> t = Lexer.tokenize("SELECT 1 -- komentar\nFROM t");
        String[] texts = {"SELECT", "1", "FROM", "t", ""};
        assertEquals(5, t.size());
        for (int i = 0; i < 5; i++) {
            assertEquals(texts[i], t.get(i).text());
        }
        assertEquals(2, Lexer.tokenize("a -- kraj").size());
    }

    @Test
    void errors() {
        LexException e = fail("SELECT 'abc");
        assertEquals("unterminated string literal", e.reason());
        assertEquals(1, e.line());
        assertEquals(8, e.column());
        assertEquals("parse error at line 1, column 8: unterminated string literal", e.getMessage());

        e = fail("a @ b");
        assertEquals("unexpected character: '@'", e.reason());
        assertEquals(1, e.line());
        assertEquals(3, e.column());

        e = fail("12abc");
        assertEquals("invalid number: 12abc", e.reason());
        assertEquals(1, e.column());

        assertEquals("unexpected character: '-'", fail("a - 1").reason());
        assertEquals("unexpected character: '.'", fail("t.c").reason());
    }

    @Test
    void multilineString() {
        List<Token> t = Lexer.tokenize("'a\nb' x");
        assertEquals("a\nb", t.get(0).text());
        assertEquals(2, t.get(1).line());
        assertEquals(4, t.get(1).column());
    }

    @Test
    void immutability() {
        List<Token> t = Lexer.tokenize("a");
        assertThrows(UnsupportedOperationException.class, () -> t.add(t.get(0)));
        assertEquals(22, Lexer.KEYWORDS.size());
        assertTrue(Lexer.KEYWORDS.contains("SELECT"));
        assertTrue(Lexer.KEYWORDS.contains("NULL"));
        assertFalse(Lexer.KEYWORDS.contains("TRUE"));
        assertFalse(Lexer.KEYWORDS.contains("INTEGER"));
        assertFalse(Lexer.KEYWORDS.contains("ORDER"));
        assertThrows(UnsupportedOperationException.class, () -> Lexer.KEYWORDS.add("X"));
    }
}
