package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MalformedInputParserTest {

    private static void assertReason(String sql, String reason) {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse(sql), sql);
        assertEquals(reason, e.reason(), sql);
    }

    @Test
    void misspelledKeywordPosition() {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse("SELET * FROM users"));
        assertEquals(1, e.line());
        assertEquals(1, e.column());
    }

    @Test
    void multilinePosition() {
        ParseException e = assertThrows(ParseException.class,
                () -> Parser.parse("SELECT *\nFROM users\nWHERE age >"));
        assertEquals("expected expression but found end of input", e.reason());
        assertEquals(3, e.line());
        assertEquals(12, e.column());
    }

    @Test
    void exactReasons() {
        assertReason("SELECT FROM t", "expected column name or * but found FROM");
        assertReason("SELECT *, a FROM t", "expected FROM but found ,");
        assertReason("SELECT a FROM", "expected identifier but found end of input");
        assertReason("INSERT INTO t VALUES (a)", "expected literal but found a");
        assertReason("INSERT INTO t VALUES ()", "expected literal but found )");
        assertReason("INSERT INTO t (1) VALUES (1)", "expected identifier but found 1");
        assertReason("INSERT t VALUES (1)", "expected INTO but found t");
        assertReason("UPDATE t SET WHERE a = 1", "expected identifier but found WHERE");
        assertReason("UPDATE t SET a 1", "expected = but found 1");
        assertReason("DELETE t", "expected FROM but found t");
        assertReason("SELECT * FROM t WHERE", "expected expression but found end of input");
    }

    @Test
    void outsideSubset() {
        String[] sqls = {
            "SELECT * FROM users ORDER BY age",
            "SELECT * FROM a JOIN b",
            "SELECT COUNT(*) FROM t",
            "SELECT * FROM a LEFT JOIN b ON a.x = b.y",
            "CREATE INDEX i ON t(a)",
            "SELECT * FROM t WHERE a != 1",
            "SELECT * FROM t WHERE a = 1 + 2",
            "SELECT DISTINCT a FROM t",
            "SELECT * FROM t GROUP BY a",
            "UPDATE t SET a = b",
        };
        for (String sql : sqls) {
            assertThrows(ParseException.class, () -> Parser.parse(sql), sql);
        }
    }

    @Test
    void prefixesNeverCrash() {
        String[] sqls = {
            "UPDATE users SET age = 23, name = 'x' WHERE id = 4 AND NOT age IS NULL",
            "INSERT INTO users (id, name) VALUES (1, 'a'), (2, NULL)",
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
}
