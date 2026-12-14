package com.algebra.lusql.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class EngineStatementSplitterTest {

    @Test
    void splitEmptyishInputs() {
        assertEquals(List.of(), StatementSplitter.split(""));
        assertEquals(List.of(), StatementSplitter.split("  ;; ; "));
        assertEquals(List.of(), StatementSplitter.split("-- samo komentar\n"));
    }

    @Test
    void splitBasic() {
        assertEquals(List.of("a", "b"), StatementSplitter.split("a; b;"));
        assertEquals(List.of("a", "b"), StatementSplitter.split("a;b"));
        assertEquals(List.of("x", "y"), StatementSplitter.split("x\n  ;\n y "));
        assertEquals(List.of("a", "b"), StatementSplitter.split("a; -- c\n; b"));
    }

    @Test
    void splitRespectsStringsAndComments() {
        assertEquals(List.of("INSERT INTO t VALUES ('a;b')", "SELECT * FROM t"),
                StatementSplitter.split("INSERT INTO t VALUES ('a;b'); SELECT * FROM t"));
        assertEquals(List.of("SELECT 'it''s;x' FROM t", "x"),
                StatementSplitter.split("SELECT 'it''s;x' FROM t; x"));
        assertEquals(List.of("SELECT a -- c;d\nFROM t"),
                StatementSplitter.split("SELECT a -- c;d\nFROM t;"));
        assertEquals(List.of("SELECT 'abc; x"), StatementSplitter.split("SELECT 'abc; x"));
    }

    @Test
    void isComplete() {
        assertTrue(StatementSplitter.isComplete("SELECT 1;"));
        assertTrue(StatementSplitter.isComplete("SELECT 1; -- c"));
        assertTrue(StatementSplitter.isComplete("SELECT 1;  \n"));
        assertTrue(StatementSplitter.isComplete("CREATE TABLE t (\n a INTEGER\n);\n"));
        assertTrue(StatementSplitter.isComplete(";"));
        assertFalse(StatementSplitter.isComplete("SELECT 1"));
        assertFalse(StatementSplitter.isComplete("SELECT ';'"));
        assertFalse(StatementSplitter.isComplete("SELECT 1 -- ;"));
        assertFalse(StatementSplitter.isComplete(""));
        assertFalse(StatementSplitter.isComplete("a; b"));
    }
}
