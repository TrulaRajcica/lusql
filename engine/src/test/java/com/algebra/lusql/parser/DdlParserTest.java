package com.algebra.lusql.parser;

import static com.algebra.lusql.catalog.Type.BIGINT;
import static com.algebra.lusql.catalog.Type.BOOLEAN;
import static com.algebra.lusql.catalog.Type.INTEGER;
import static com.algebra.lusql.catalog.Type.TEXT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DdlParserTest {

    private static void assertReason(String sql, String reason) {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse(sql), sql);
        assertEquals(reason, e.reason(), sql);
    }

    @Test
    void createTableBasic() {
        CreateTableStmt expected = new CreateTableStmt("users", List.of(
                new ColumnDef("id", INTEGER, true),
                new ColumnDef("name", TEXT, true),
                new ColumnDef("age", INTEGER, true),
                new ColumnDef("city_id", INTEGER, true)));
        assertEquals(expected, Parser.parse(
                "CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);"));
        assertEquals(expected, Parser.parse(
                "CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER)"));
    }

    @Test
    void createTableCaseAndAliases() {
        Statement s = Parser.parse(
                "create table T (a integer NOT NULL, b varchar, c BigInt, d boolean, text TEXT, count INTEGER, order INTEGER)");
        assertEquals(new CreateTableStmt("T", List.of(
                new ColumnDef("a", INTEGER, false),
                new ColumnDef("b", TEXT, true),
                new ColumnDef("c", BIGINT, true),
                new ColumnDef("d", BOOLEAN, true),
                new ColumnDef("text", TEXT, true),
                new ColumnDef("count", INTEGER, true),
                new ColumnDef("order", INTEGER, true))), s);
    }

    @Test
    void unknownTypeHasPosition() {
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse("CREATE TABLE t (a FOO)"));
        assertEquals("unknown type: FOO", e.reason());
        assertEquals(1, e.line());
        assertEquals(19, e.column());
    }

    @Test
    void duplicateColumnsAccepted() {
        assertInstanceOf(CreateTableStmt.class, Parser.parse("CREATE TABLE t (a INTEGER, a TEXT)"));
    }

    @Test
    void createTableErrors() {
        assertReason("CREATE TABLE t ()", "expected identifier but found )");
        assertReason("CREATE TABLE t (a INTEGER,)", "expected identifier but found )");
        assertReason("CREATE TABLE t (a INTEGER", "expected , or ) but found end of input");
        assertReason("CREATE TABLE select (a INTEGER)", "expected identifier but found SELECT");
        assertReason("CREATE t (a INTEGER)", "expected TABLE but found t");
        assertReason("CREATE TABLE t (a NULL)", "expected type name but found NULL");
        assertReason("CREATE TABLE t (a INTEGER NOT)", "expected NULL but found )");
    }

    @Test
    void dropTable() {
        assertEquals(new DropTableStmt("t", false), Parser.parse("DROP TABLE t"));
        assertEquals(new DropTableStmt("t", true), Parser.parse("drop table if exists t;"));
        assertReason("DROP TABLE IF t", "expected EXISTS but found t");
        assertReason("DROP t", "expected TABLE but found t");
    }

    @Test
    void alterTable() {
        assertEquals(new AlterTableAddColumnStmt("t", new ColumnDef("c", BOOLEAN, true)),
                Parser.parse("ALTER TABLE t ADD COLUMN c BOOLEAN"));
        assertEquals(new AlterTableAddColumnStmt("t", new ColumnDef("c", INTEGER, false)),
                Parser.parse("ALTER TABLE t ADD COLUMN c INTEGER NOT NULL"));
        assertReason("ALTER TABLE t ADD c BOOLEAN", "expected COLUMN but found c");
    }

    @Test
    void parseEntryPointErrors() {
        assertReason("", "expected statement but found end of input");
        assertReason(";", "expected statement but found ;");
        ParseException e = assertThrows(ParseException.class, () -> Parser.parse("SELET * FROM users"));
        assertEquals("parse error at line 1, column 1: expected statement but found SELET", e.getMessage());
        assertReason("DROP TABLE t; DROP TABLE u", "expected end of input but found DROP");
        assertReason("DROP TABLE t x", "expected end of input but found x");
    }

    @Test
    void parseAll() {
        List<Statement> l = Parser.parseAll("CREATE TABLE a (x INTEGER); DROP TABLE a;");
        assertEquals(2, l.size());
        assertInstanceOf(CreateTableStmt.class, l.get(0));
        assertInstanceOf(DropTableStmt.class, l.get(1));

        assertTrue(Parser.parseAll("").isEmpty());
        assertTrue(Parser.parseAll(";;  -- komentar\n;").isEmpty());
        assertEquals(2, Parser.parseAll("DROP TABLE a; DROP TABLE b").size());

        ParseException e = assertThrows(ParseException.class, () -> Parser.parseAll("DROP TABLE a DROP TABLE b"));
        assertEquals("expected ; but found DROP", e.reason());

        ParseException e2 = assertThrows(ParseException.class,
                () -> Parser.parseAll("DROP TABLE a;\nDROP TABLE b;\nDROP c;"));
        assertEquals(3, e2.line());
        assertEquals(6, e2.column());
        assertEquals("expected TABLE but found c", e2.reason());

        assertThrows(UnsupportedOperationException.class, () -> l.add(new DropTableStmt("z", false)));
    }
}
