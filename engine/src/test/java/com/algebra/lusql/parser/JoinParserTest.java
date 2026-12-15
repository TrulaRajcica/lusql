package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.Token;
import com.algebra.lusql.lexer.TokenType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class JoinParserTest {

    private static SelectStmt sel(String sql) {
        return (SelectStmt) Parser.parse(sql);
    }

    private static ColumnRef c(String t, String n) {
        return new ColumnRef(t, n);
    }

    private static BinaryExpr eq(Expr l, Expr r) {
        return new BinaryExpr(BinaryOp.EQ, l, r);
    }

    private static String reason(String sql) {
        return assertThrows(ParseException.class, () -> Parser.parse(sql)).reason();
    }

    @Test
    void singleJoinWithAliases() {
        Statement s = Parser.parse("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id");
        assertEquals(
                new SelectStmt(false, List.of(c("u", "name"), c("c", "name")), "users", "u",
                        List.of(new JoinClause("cities", "c", eq(c("u", "city_id"), c("c", "id")))), null),
                s);
    }

    @Test
    void twoJoinsAndWhere() {
        SelectStmt s = sel("SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
                + "JOIN orders o ON o.user_id = u.id WHERE u.age > 20");
        assertEquals(2, s.joins().size());
        assertEquals("cities", s.joins().get(0).table());
        assertEquals("c", s.joins().get(0).alias());
        assertEquals("orders", s.joins().get(1).table());
        assertEquals("o", s.joins().get(1).alias());
        assertEquals(new BinaryExpr(BinaryOp.GT, c("u", "age"), new Literal(20L, Type.INTEGER)), s.where());
    }

    @Test
    void withoutAliases() {
        SelectStmt s = sel("SELECT * FROM users JOIN cities ON city_id = cities.id");
        assertTrue(s.selectAll());
        assertNull(s.alias());
        assertEquals(List.of(new JoinClause("cities", null, eq(c(null, "city_id"), c("cities", "id")))), s.joins());
    }

    @Test
    void innerAndCaseInsensitive() {
        assertEquals(sel("SELECT * FROM a JOIN b ON a.x = b.y"), sel("SELECT * FROM a INNER JOIN b ON a.x = b.y"));
        assertEquals(1, sel("select * from a join b on a.x = b.y").joins().size());
    }

    @Test
    void noJoinShapes() {
        SelectStmt s = sel("SELECT u.name FROM users u WHERE u.age > 30");
        assertEquals("u", s.alias());
        assertTrue(s.joins().isEmpty());
        assertEquals(new SelectStmt(true, List.of(), "users", null), Parser.parse("SELECT * FROM users"));
        SelectStmt p = sel("SELECT * FROM users");
        assertNull(p.alias());
        assertTrue(p.joins().isEmpty());
    }

    @Test
    void qualifiedInDmlAndPrinting() {
        DeleteStmt d = (DeleteStmt) Parser.parse("DELETE FROM users WHERE users.id = 1");
        assertEquals(eq(c("users", "id"), new Literal(1L, Type.INTEGER)), d.where());
        UpdateStmt u = (UpdateStmt) Parser.parse("UPDATE users SET age = 1 WHERE users.id = 1");
        assertEquals(eq(c("users", "id"), new Literal(1L, Type.INTEGER)), u.where());

        SelectStmt s = sel("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id");
        assertEquals("(u.city_id = c.id)", AstPrinter.print(s.joins().get(0).on()));
        SelectStmt p = sel("SELECT * FROM a JOIN b ON (a.x = b.y OR a.x IS NULL) AND NOT b.z = 1");
        assertEquals("(((a.x = b.y) OR (a.x IS NULL)) AND (NOT (b.z = 1)))",
                AstPrinter.print(p.joins().get(0).on()));
    }

    @Test
    void lexer() {
        assertTypes("u.name", TokenType.IDENTIFIER, TokenType.DOT, TokenType.IDENTIFIER, TokenType.EOF);
        List<Token> t = Lexer.tokenize("1.5");
        assertEquals(
                List.of(TokenType.INTEGER_LITERAL, TokenType.DOT, TokenType.INTEGER_LITERAL, TokenType.EOF),
                t.stream().map(Token::type).toList());
        assertEquals("1", t.get(0).text());
        assertEquals("5", t.get(2).text());
        for (String w : List.of("join", "On", "inner")) {
            Token k = Lexer.tokenize(w).get(0);
            assertEquals(TokenType.KEYWORD, k.type());
            assertEquals(w.toUpperCase(), k.text());
        }
        assertTrue(Lexer.KEYWORDS.containsAll(
                List.of("JOIN", "ON", "INNER", "LEFT", "RIGHT", "FULL", "OUTER", "CROSS")));
        assertEquals(30, Lexer.KEYWORDS.size());
    }

    private static void assertTypes(String sql, TokenType... types) {
        assertEquals(Arrays.asList(types), Lexer.tokenize(sql).stream().map(Token::type).toList());
    }

    @Test
    void errorReasons() {
        assertEquals("expected ON but found end of input", reason("SELECT * FROM a JOIN b"));
        assertEquals("expected identifier but found ON", reason("SELECT * FROM a JOIN ON x = y"));
        assertEquals("expected expression but found end of input", reason("SELECT * FROM a JOIN b ON"));
        assertEquals("expected identifier but found FROM", reason("SELECT u. FROM users u"));
        assertEquals("expected identifier but found *", reason("SELECT u.* FROM users u"));
        assertEquals("expected end of input but found LEFT", reason("SELECT * FROM a LEFT JOIN b ON a.x = b.y"));
        assertEquals("expected end of input but found CROSS", reason("SELECT * FROM a CROSS JOIN b"));
        assertEquals("expected JOIN but found b", reason("SELECT * FROM a INNER b ON x = y"));
        assertEquals("expected end of input but found c", reason("SELECT * FROM a b c"));
        assertEquals("expected end of input but found ,", reason("SELECT * FROM a, b"));
        assertEquals("expected end of input but found .", reason("SELECT * FROM t WHERE a = 1.5"));
    }

    @Test
    void recordValidation() {
        Expr e = c(null, "x");
        assertThrows(IllegalArgumentException.class, () -> new JoinClause(" ", null, e));
        assertThrows(IllegalArgumentException.class, () -> new JoinClause("t", " ", e));
        assertThrows(NullPointerException.class, () -> new JoinClause("t", null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new SelectStmt(true, List.of(), "t", " ", List.of(), null));
        List<JoinClause> withNull = new ArrayList<>();
        withNull.add(null);
        assertThrows(NullPointerException.class,
                () -> new SelectStmt(true, List.of(), "t", null, withNull, null));
        List<JoinClause> src = new ArrayList<>();
        SelectStmt s = new SelectStmt(true, List.of(), "t", null, src, null);
        src.add(new JoinClause("u", null, e));
        assertTrue(s.joins().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> s.joins().add(new JoinClause("u", null, e)));
    }

    @Test
    void prefixesNeverCrash() {
        String sql = "SELECT u.name, c.name FROM users u INNER JOIN cities c ON u.city_id = c.id "
                + "JOIN orders o ON o.user_id = u.id WHERE u.age > 20";
        for (int i = 0; i <= sql.length(); i++) {
            String prefix = sql.substring(0, i);
            try {
                Parser.parse(prefix);
            } catch (ParseException expected) {
                // dopušteno
            }
        }
    }
}
