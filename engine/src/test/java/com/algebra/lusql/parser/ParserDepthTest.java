package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ParserDepthTest {
    private static final String REASON = "expression nested too deeply (max 200)";

    private static String parens(int k, String inner) {
        return "(".repeat(k) + inner + ")".repeat(k);
    }

    private static void assertTooDeep(ParseException e, int column) {
        assertEquals(REASON, e.reason());
        assertEquals(1, e.line());
        assertEquals(column, e.column());
    }

    @Test
    void deepParensRejected() {
        ParseException e =
                assertThrows(ParseException.class, () -> Parser.parseExpression(parens(10000, "a")));
        assertTooDeep(e, 201);
        assertEquals("parse error at line 1, column 201: " + REASON, e.getMessage());
    }

    @Test
    void deepNotRejected() {
        ParseException e = assertThrows(
                ParseException.class, () -> Parser.parseExpression("NOT ".repeat(10000) + "a"));
        assertTooDeep(e, 801);
    }

    @Test
    void throughStatements() {
        ParseException e1 = assertThrows(
                ParseException.class, () -> Parser.parse("SELECT a FROM t WHERE " + parens(10000, "a")));
        assertTooDeep(e1, 223);
        ParseException e2 = assertThrows(ParseException.class,
                () -> Parser.parseAll("DELETE FROM t WHERE " + "NOT ".repeat(10000) + "a"));
        assertTooDeep(e2, 821);
        ParseException e3 = assertThrows(ParseException.class,
                () -> Parser.parse("SELECT a FROM t WHERE a = " + parens(10000, "b")));
        assertEquals(REASON, e3.reason());
    }

    @Test
    void boundary() {
        assertEquals(new ColumnRef(null, "a"), Parser.parseExpression(parens(199, "a")));
        ParseException e = assertThrows(ParseException.class, () -> Parser.parseExpression(parens(200, "a")));
        assertTooDeep(e, 201);

        Expr ok = Parser.parseExpression("NOT ".repeat(199) + "a");
        for (int i = 0; i < 199; i++) {
            NotExpr n = assertInstanceOf(NotExpr.class, ok);
            ok = n.operand();
        }
        assertEquals(new ColumnRef(null, "a"), ok);
        ParseException e2 = assertThrows(
                ParseException.class, () -> Parser.parseExpression("NOT ".repeat(200) + "a"));
        assertTooDeep(e2, 801);
    }

    @Test
    void reasonableDepth() {
        assertEquals("(a = 1)", AstPrinter.print(Parser.parseExpression(parens(50, "a = 1"))));
        Parser.parseExpression("NOT ".repeat(50) + "a");
        Parser.parseExpression("NOT (".repeat(30) + "a IS NULL" + ")".repeat(30));
        Parser.parse("SELECT a FROM t WHERE " + parens(50, "a > 1 AND b = 2"));
    }

    @Test
    void counterNotCumulative() {
        Expr e = Parser.parseExpression("(a = 1) AND ".repeat(1000) + "(b = 2)");
        BinaryExpr b = assertInstanceOf(BinaryExpr.class, e);
        assertEquals(BinaryOp.AND, b.op());
    }

    @Test
    void parserUsableAfterRejection() {
        assertThrows(ParseException.class, () -> Parser.parseExpression(parens(10000, "a")));
        assertEquals("(a OR (b AND c))", AstPrinter.print(Parser.parseExpression("a OR b AND c")));
    }
}
