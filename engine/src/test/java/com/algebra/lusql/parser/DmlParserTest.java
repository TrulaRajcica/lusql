package com.algebra.lusql.parser;

import static com.algebra.lusql.catalog.Type.BOOLEAN;
import static com.algebra.lusql.catalog.Type.INTEGER;
import static com.algebra.lusql.catalog.Type.TEXT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DmlParserTest {

    private static Literal intLit(long v) {
        return new Literal(Long.valueOf(v), INTEGER);
    }

    @Test
    void insertMultiRow() {
        InsertStmt s = assertInstanceOf(InsertStmt.class, Parser.parse(
                "INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);"));
        assertEquals("users", s.table());
        assertEquals(List.of(), s.columns());
        assertEquals(4, s.rows().size());
        for (List<Literal> r : s.rows()) {
            assertEquals(4, r.size());
        }
        assertEquals(intLit(1000), s.rows().get(3).get(0));
        assertEquals(Literal.NULL, s.rows().get(1).get(2));
    }

    @Test
    void insertColumnListAndLiterals() {
        InsertStmt s = assertInstanceOf(InsertStmt.class,
                Parser.parse("INSERT INTO users (id, name) VALUES (5, 'Eve')"));
        assertEquals(List.of("id", "name"), s.columns());
        InsertStmt t = assertInstanceOf(InsertStmt.class,
                Parser.parse("INSERT INTO t VALUES (-7, TRUE, 'it''s')"));
        assertEquals(List.of(intLit(-7), new Literal(Boolean.TRUE, BOOLEAN), new Literal("it's", TEXT)),
                t.rows().get(0));
    }

    @Test
    void update() {
        assertEquals(
                new UpdateStmt("users", List.of(new Assignment("age", intLit(23))),
                        new BinaryExpr(BinaryOp.EQ, new ColumnRef(null, "id"), intLit(4))),
                Parser.parse("UPDATE users SET age = 23 WHERE id = 4"));
        UpdateStmt u = assertInstanceOf(UpdateStmt.class, Parser.parse("UPDATE users SET age = 30, name = 'X'"));
        assertEquals(2, u.assignments().size());
        assertNull(u.where());
        assertInstanceOf(UpdateStmt.class, Parser.parse("UPDATE users SET age='x' WHERE id=1"));
    }

    @Test
    void delete() {
        DeleteStmt d = assertInstanceOf(DeleteStmt.class, Parser.parse("DELETE FROM users WHERE id = 4"));
        BinaryExpr w = assertInstanceOf(BinaryExpr.class, d.where());
        assertEquals(BinaryOp.EQ, w.op());
        DeleteStmt all = assertInstanceOf(DeleteStmt.class, Parser.parse("DELETE FROM users"));
        assertNull(all.where());
    }

    @Test
    void select() {
        assertEquals(
                new SelectStmt(false, List.of(new ColumnRef(null, "name"), new ColumnRef(null, "age")), "users",
                        new BinaryExpr(BinaryOp.GT, new ColumnRef(null, "age"), intLit(30))),
                Parser.parse("SELECT name, age FROM users WHERE age > 30"));
        SelectStmt all = assertInstanceOf(SelectStmt.class, Parser.parse("SELECT * FROM users"));
        assertTrue(all.selectAll());
        assertTrue(all.columns().isEmpty());
        assertNull(all.where());
        SelectStmt order = assertInstanceOf(SelectStmt.class, Parser.parse("SELECT age, name FROM users"));
        assertFalse(order.selectAll());
        assertEquals(List.of(new ColumnRef(null, "age"), new ColumnRef(null, "name")), order.columns());
        assertInstanceOf(SelectStmt.class, Parser.parse("SELECT nope FROM bar"));
    }

    @Test
    void whereUsesExpressionParser() {
        assertEquals("(a OR (b AND c))",
                AstPrinter.print(((SelectStmt) Parser.parse("SELECT * FROM t WHERE a OR b AND c")).where()));
        assertEquals("(a OR (b AND c))",
                AstPrinter.print(((UpdateStmt) Parser.parse("UPDATE t SET x = 1 WHERE a OR b AND c")).where()));
        assertEquals("(a OR (b AND c))",
                AstPrinter.print(((DeleteStmt) Parser.parse("DELETE FROM t WHERE a OR b AND c")).where()));
        SelectStmt s = (SelectStmt) Parser.parse("SELECT * FROM users WHERE age IS NULL");
        assertEquals(new IsNullExpr(new ColumnRef(null, "age"), false), s.where());
    }

    @Test
    void parseAllFixture() {
        List<Statement> all = Parser.parseAll(
                "CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);\n"
                        + "CREATE TABLE cities (id INTEGER, name TEXT);\n"
                        + "CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER);\n"
                        + "INSERT INTO users  VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);\n"
                        + "INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');\n"
                        + "INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);");
        assertEquals(6, all.size());
        for (int i = 0; i < 3; i++) {
            assertInstanceOf(CreateTableStmt.class, all.get(i));
            assertInstanceOf(InsertStmt.class, all.get(i + 3));
        }
        assertEquals(3, ((InsertStmt) all.get(4)).rows().size());

        List<Statement> two = Parser.parseAll("INSERT INTO t VALUES ('a;b'); DELETE FROM t");
        assertEquals(2, two.size());
        assertEquals("a;b", ((InsertStmt) two.get(0)).rows().get(0).get(0).value());
        assertInstanceOf(DeleteStmt.class, two.get(1));
    }
}
