package com.algebra.lusql.parser;

import static com.algebra.lusql.catalog.IndexKind.BTREE;
import static com.algebra.lusql.catalog.IndexKind.HASH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.lexer.Lexer;
import java.util.List;
import org.junit.jupiter.api.Test;

class IndexParserTest {

    private static String p(String s) {
        return AstPrinter.print(Parser.parseExpression(s));
    }

    private static void assertReason(String sql, String reason) {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse(sql), sql);
        assertEquals(reason, e.reason(), sql);
    }

    private static void assertExprReason(String expr, String reason) {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parseExpression(expr), expr);
        assertEquals(reason, e.reason(), expr);
    }

    // (1)
    @Test
    void createIndexParses() {
        assertEquals(new CreateIndexStmt("idx_users_id", "users", "id", HASH),
                Parser.parse("CREATE INDEX idx_users_id ON users(id) USING HASH;"));
        assertEquals(new CreateIndexStmt("idx_users_age", "users", "age", BTREE),
                Parser.parse("create index idx_users_age on users (age) using btree"));
        assertEquals(new CreateIndexStmt("index", "t", "using", HASH),
                Parser.parse("CREATE INDEX index ON t(using) USING Hash"));
    }

    // (2)
    @Test
    void createIndexErrors() {
        assertReason("CREATE INDEX i ON t(a)", "expected USING but found end of input");
        assertReason("CREATE INDEX i ON t(a) USING GIN", "expected HASH or BTREE but found GIN");
        assertReason("CREATE INDEX i ON t(a, b) USING HASH", "expected ) but found ,");
        assertReason("CREATE INDEX i t(a) USING HASH", "expected ON but found t");
        assertReason("CREATE INDEX ON t(a) USING HASH", "expected identifier but found ON");
        assertReason("CREATE INDEX i ON t a USING HASH", "expected ( but found a");
        assertReason("CREATE INDEX i ON t() USING HASH", "expected identifier but found )");
        assertReason("CREATE t (a INTEGER)", "expected TABLE but found t");
    }

    // (3)
    @Test
    void betweenDesugarsAndPrecedence() {
        assertEquals("((age >= 20) AND (age <= 40))", p("age BETWEEN 20 AND 40"));
        assertEquals("(((a >= 1) AND (a <= 2)) AND b)", p("a BETWEEN 1 AND 2 AND b"));
        assertEquals("(((a >= 1) AND (a <= 2)) OR c)", p("a BETWEEN 1 AND 2 OR c"));
        assertEquals("(c OR ((a >= 1) AND (a <= 2)))", p("c OR a BETWEEN 1 AND 2"));
        assertEquals("(NOT ((a >= 1) AND (a <= 2)))", p("NOT a BETWEEN 1 AND 2"));
        assertEquals("(((a >= 1) AND (a <= 2)) IS NULL)", p("a BETWEEN 1 AND 2 IS NULL"));
        assertEquals("((a >= b) AND (a <= 'x'))", p("a between (b) and 'x'"));
        assertEquals("((u.age >= NULL) AND (u.age <= 5))", p("u.age BETWEEN NULL AND 5"));
        assertEquals("(between = 1)", p("between = 1"));
    }

    // (4)
    @Test
    void betweenErrors() {
        assertExprReason("a BETWEEN 1", "expected AND but found end of input");
        assertExprReason("a BETWEEN AND 2", "expected expression but found AND");
        assertExprReason("a BETWEEN 1 OR 2", "expected AND but found OR");
        assertExprReason("a NOT BETWEEN 1 AND 2", "expected end of input but found NOT");
        assertExprReason("a = 1 BETWEEN 0 AND 2", "expected end of input but found BETWEEN");
        assertExprReason("a BETWEEN 1 AND 2 = TRUE", "expected end of input but found =");
    }

    // (5)
    @Test
    void betweenInStatements() {
        SelectStmt s = assertInstanceOf(SelectStmt.class,
                Parser.parse("SELECT * FROM users WHERE age BETWEEN 20 AND 40"));
        assertEquals("((age >= 20) AND (age <= 40))", AstPrinter.print(s.where()));
        DeleteStmt d = assertInstanceOf(DeleteStmt.class,
                Parser.parse("DELETE FROM users WHERE age BETWEEN 20 AND 40;"));
        assertEquals("((age >= 20) AND (age <= 40))", AstPrinter.print(d.where()));
        UpdateStmt u = assertInstanceOf(UpdateStmt.class,
                Parser.parse("UPDATE users SET name = 'x' WHERE id BETWEEN 1 AND 3 OR age IS NULL"));
        assertNotNull(u.where());
        assertEquals("(((id >= 1) AND (id <= 3)) OR (age IS NULL))", AstPrinter.print(u.where()));
    }

    // (6)
    @Test
    void noRegression() {
        assertEquals("(a OR (b AND c))", p("a OR b AND c"));
        assertEquals(30, Lexer.KEYWORDS.size());
        for (String w : List.of("INDEX", "USING", "HASH", "BTREE", "BETWEEN")) {
            assertFalse(Lexer.KEYWORDS.contains(w), w);
        }
        assertInstanceOf(CreateTableStmt.class, Parser.parse("CREATE TABLE index (between INTEGER)"));
    }

    // (7)
    @Test
    void prefixesNeverCrash() {
        String[] sqls = {
            "CREATE INDEX idx_users_age ON users(age) USING BTREE",
            "SELECT * FROM t WHERE a BETWEEN 1 AND 2 AND NOT b IS NULL",
        };
        for (String sql : sqls) {
            for (int k = 0; k <= sql.length(); k++) {
                String prefix = sql.substring(0, k);
                try {
                    Parser.parse(prefix);
                } catch (ParseException expected) {
                    // dozvoljeno
                }
            }
        }
    }

    // (8)
    @Test
    void recordValidationAndSealed() {
        assertThrows(IllegalArgumentException.class, () -> new CreateIndexStmt(" ", "t", "a", HASH));
        assertThrows(IllegalArgumentException.class, () -> new CreateIndexStmt("i", "", "a", HASH));
        assertThrows(IllegalArgumentException.class, () -> new CreateIndexStmt("i", "t", " ", BTREE));
        assertThrows(NullPointerException.class, () -> new CreateIndexStmt("i", "t", "a", null));
        assertThrows(NullPointerException.class, () -> new CreateIndexStmt(null, "t", "a", HASH));
        assertEquals(8, Statement.class.getPermittedSubclasses().length);
    }
}
