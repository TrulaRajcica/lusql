package com.algebra.lusql.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.parser.ParseException;
import java.util.List;
import org.junit.jupiter.api.Test;

class EngineTest {

    private static Engine seeded() {
        Engine e = new Engine();
        assertEquals("OK", e.execute("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER)").render());
        assertEquals("OK", e.execute("CREATE TABLE cities (id INTEGER, name TEXT);").render());
        assertEquals("OK", e.execute("CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER)").render());
        assertEquals("4 rows inserted", e.execute(
                "INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)").render());
        assertEquals("3 rows inserted",
                e.execute("INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')").render());
        assertEquals("4 rows inserted",
                e.execute("INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)").render());
        return e;
    }

    private static SqlException fail(Engine e, String sql) {
        return assertThrows(SqlException.class, () -> e.execute(sql));
    }

    @Test
    void selectWithAndWithoutSemicolon() {
        Engine e = seeded();
        String expected = "name | age\n-----+----\nCy   | 40\n(1 row)";
        assertEquals(expected, e.execute("SELECT name, age FROM users WHERE age > 30;").render());
        assertEquals(expected, e.execute("SELECT name, age FROM users WHERE age > 30").render());
    }

    @Test
    void errorsAreSqlExceptions() {
        Engine e = seeded();
        SqlException p = fail(e, "SELEC * FROM users");
        assertTrue(p.getMessage().startsWith("parse error at line 1, column 1:"), p.getMessage());
        assertInstanceOf(ParseException.class, p.getCause());

        SqlException a = fail(e, "SELECT * FROM nope");
        assertEquals("no such table: nope", a.getMessage());
        assertInstanceOf(AnalysisException.class, a.getCause());

        assertTrue(fail(e, "CREATE TABLE x (a FOO)").getMessage().contains("unknown type: FOO"));
        assertEquals("table already exists: users", fail(e, "CREATE TABLE users (a INTEGER)").getMessage());
        assertTrue(fail(e, "SELECT * FROM t WHERE " + "(".repeat(10000) + "a" + ")".repeat(10000))
                .getMessage().contains("expression nested too deeply"));
    }

    @Test
    void failedStatementChangesNothing() {
        Engine e = seeded();
        String before = e.execute("SELECT * FROM users").render();
        SqlException ex = fail(e, "UPDATE users SET age = 'x' WHERE id = 1");
        assertEquals("type mismatch: column age is INTEGER but value is TEXT", ex.getMessage());
        assertEquals(before, e.execute("SELECT * FROM users").render());
    }

    @Test
    void oneStatementPerCall() {
        Engine e = new Engine();
        fail(e, "CREATE TABLE a (x INTEGER); CREATE TABLE b (y INTEGER)");
        assertEquals(List.of(), e.tableNames());
    }

    @Test
    void schemaAndTableNames() {
        Engine e = seeded();
        assertEquals(List.of("users", "cities", "orders"), e.tableNames());
        assertEquals("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER);",
                e.schemaSql("users"));
        e.execute("CREATE TABLE n (id INTEGER NOT NULL, v VARCHAR)");
        assertEquals("CREATE TABLE n (id INTEGER NOT NULL, v TEXT);", e.schemaSql("n"));
        assertEquals("no such table: nope",
                assertThrows(SqlException.class, () -> e.schemaSql("nope")).getMessage());
    }

    @Test
    void alterAddsColumn() {
        Engine e = seeded();
        assertEquals(4, e.execute("SELECT * FROM users").columns().size());
        e.execute("ALTER TABLE users ADD COLUMN c BOOLEAN");
        assertEquals(5, e.execute("SELECT * FROM users").columns().size());
    }

    @Test
    void enginesAreIsolated() {
        Engine a = seeded();
        Engine b = new Engine();
        assertEquals(List.of(), b.tableNames());
        fail(b, "SELECT * FROM users");
        b.execute("CREATE TABLE only_b (x INTEGER)");
        assertEquals(List.of("users", "cities", "orders"), a.tableNames());
    }
}
