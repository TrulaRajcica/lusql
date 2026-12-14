package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.catalog.Type;
import org.junit.jupiter.api.Test;

class ExpressionParserTest {

    private static String p(String s) {
        return AstPrinter.print(Parser.parseExpression(s));
    }

    private static ParseException fails(String s) {
        return assertThrows(ParseException.class, () -> Parser.parseExpression(s));
    }

    private static void assertError(String sql, String reason, int line, int column) {
        ParseException e = fails(sql);
        assertEquals(reason, e.reason());
        assertEquals(line, e.line(), "line");
        assertEquals(column, e.column(), "column");
    }

    // (1)
    @Test
    void andBindsTighterThanOr() {
        assertEquals("(a OR (b AND c))", p("a OR b AND c"));
        assertEquals("((a AND b) OR c)", p("a AND b OR c"));
    }

    // (2)
    @Test
    void andOrAreLeftAssociative() {
        assertEquals("((a OR b) OR c)", p("a OR b OR c"));
        assertEquals("((a AND b) AND c)", p("a AND b AND c"));
    }

    // (3)
    @Test
    void parenthesesOverridePrecedenceAndCreateNoNode() {
        assertEquals("((a OR b) AND c)", p("(a OR b) AND c"));
        assertEquals("a", p("((((a))))"));
        assertEquals(new ColumnRef(null, "a"), Parser.parseExpression("((((a))))"));
    }

    // (4)
    @Test
    void comparisons() {
        assertEquals("((age > 20) AND (city_id = 10))", p("age > 20 AND city_id = 10"));
        String[] ops = {"=", "<>", "<", "<=", ">", ">="};
        BinaryOp[] expected = {BinaryOp.EQ, BinaryOp.NE, BinaryOp.LT, BinaryOp.LE, BinaryOp.GT, BinaryOp.GE};
        for (int i = 0; i < ops.length; i++) {
            Expr e = Parser.parseExpression("a " + ops[i] + " 1");
            BinaryExpr b = assertInstanceOf(BinaryExpr.class, e);
            assertEquals(expected[i], b.op(), ops[i]);
            assertEquals(new ColumnRef(null, "a"), b.left());
            assertEquals(new Literal(1L, Type.INTEGER), b.right());
        }
    }

    // (5)
    @Test
    void notPrecedence() {
        assertEquals("((NOT (a = 1)) AND b)", p("NOT a = 1 AND b"));
        assertEquals("(NOT (NOT a))", p("NOT NOT a"));
    }

    // (6)
    @Test
    void isNull() {
        assertEquals("(a IS NULL)", p("a IS NULL"));
        assertEquals("((a IS NOT NULL) OR (b = 2))", p("a IS NOT NULL OR b = 2"));
        assertEquals("(NOT (a IS NULL))", p("NOT a IS NULL"));
        assertEquals("((a = b) IS NULL)", p("a = b IS NULL"));
        IsNullExpr neg = assertInstanceOf(IsNullExpr.class, Parser.parseExpression("a IS NOT NULL"));
        assertTrue(neg.negated());
        IsNullExpr pos = assertInstanceOf(IsNullExpr.class, Parser.parseExpression("a IS NULL"));
        assertFalse(pos.negated());
    }

    // (7)
    @Test
    void mixed() {
        assertEquals("((a = 1) OR ((b = 2) AND (NOT (c IS NULL))))", p("a = 1 OR b = 2 AND NOT c IS NULL"));
    }

    // (8)
    @Test
    void literals() {
        Expr thousand = Parser.parseExpression("1000");
        assertEquals(new Literal(1000L, Type.INTEGER), thousand);
        assertInstanceOf(Long.class, ((Literal) thousand).value());
        assertEquals(new Literal(-5L, Type.INTEGER), Parser.parseExpression("-5"));
        assertEquals(new Literal("it's", Type.TEXT), Parser.parseExpression("'it''s'"));
        assertEquals(new Literal(true, Type.BOOLEAN), Parser.parseExpression("true"));
        assertEquals(Literal.NULL, Parser.parseExpression("NULL"));
        assertEquals("(a = NULL)", p("a = NULL"));
        BinaryExpr eqNull = assertInstanceOf(BinaryExpr.class, Parser.parseExpression("a = NULL"));
        assertEquals(Literal.NULL, eqNull.right());
    }

    // (9)
    @Test
    void keywordsCaseInsensitiveIdentifiersPreserved() {
        assertEquals("(a OR (b AND c))", p("a or b AND c"));
        assertEquals("(a OR (b AND C))", p("a Or b and C"));
    }

    // (10)
    @Test
    void errors() {
        ParseException chained = fails("a = b = c");
        assertEquals("expected end of input but found =", chained.reason());
        assertEquals(1, chained.line());
        assertEquals(7, chained.column());
        assertEquals("parse error at line 1, column 7: expected end of input but found =", chained.getMessage());

        assertError("a AND", "expected expression but found end of input", 1, 6);
        assertEquals("expected ) but found end of input", fails("(a OR b").reason());
        assertError("", "expected expression but found end of input", 1, 1);
        assertEquals("expected end of input but found b", fails("a b").reason());
        assertEquals("expected NULL but found 5", fails("a IS 5").reason());
        assertEquals("expected expression but found NOT", fails("a = NOT b").reason());
        assertError("'abc", "unterminated string literal", 1, 1);
        assertEquals("unexpected character: '@'", fails("a @ b").reason());
    }

    // (11)
    @Test
    void errorPositionOnSecondLine() {
        assertError("a = 1 AND\n  OR b", "expected expression but found OR", 2, 3);
    }
}
