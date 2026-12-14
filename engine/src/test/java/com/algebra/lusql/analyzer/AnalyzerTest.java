package com.algebra.lusql.analyzer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.Parser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AnalyzerTest {

    private static final TableSchema USERS = new TableSchema("users", List.of(
            new Column("id", Type.INTEGER, true),
            new Column("name", Type.TEXT, true),
            new Column("age", Type.INTEGER, true),
            new Column("city_id", Type.INTEGER, true)));

    private static final TableSchema N = new TableSchema("n", List.of(
            new Column("id", Type.INTEGER, false),
            new Column("v", Type.TEXT, true)));

    private Catalog catalog;
    private Analyzer analyzer;

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        catalog.create(USERS);
        catalog.create(N);
        analyzer = new Analyzer(catalog);
    }

    private BoundStatement analyze(String sql) {
        return analyzer.analyze(Parser.parse(sql));
    }

    private void assertError(String sql, String message) {
        AnalysisException ex = assertThrows(AnalysisException.class, () -> analyze(sql));
        assertEquals(message, ex.getMessage());
    }

    private void assertCatalogUnchanged() {
        assertEquals(List.of("users", "n"), catalog.tableNames());
        assertEquals(USERS, catalog.get("users"));
        assertEquals(N, catalog.get("n"));
    }

    // (1) CREATE

    @Test
    void createTableBindsSchemaWithoutTouchingCatalog() {
        BoundStatement b = analyze("CREATE TABLE t (a INTEGER NOT NULL, b VARCHAR)");
        assertEquals(new BoundCreateTable(new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, false),
                new Column("b", Type.TEXT, true)))), b);
        assertFalse(catalog.exists("t"));
        assertCatalogUnchanged();
    }

    @Test
    void createTableErrors() {
        assertError("CREATE TABLE users (x INTEGER)", "table already exists: users");
        assertError("CREATE TABLE t (a INTEGER, a TEXT)", "duplicate column: a");
        assertCatalogUnchanged();
    }

    // (2) DROP

    @Test
    void dropTable() {
        assertError("DROP TABLE nope", "no such table: nope");
        assertEquals(new BoundDropTable("nope", false), analyze("DROP TABLE IF EXISTS nope"));
        assertEquals(new BoundDropTable("users", true), analyze("DROP TABLE users"));
        assertCatalogUnchanged();
    }

    // (3) ALTER

    @Test
    void alterAddColumn() {
        assertError("ALTER TABLE nope ADD COLUMN c INTEGER", "no such table: nope");
        assertError("ALTER TABLE users ADD COLUMN c INTEGER NOT NULL",
                "invalid schema: added column c must be nullable");
        assertError("ALTER TABLE users ADD COLUMN age TEXT", "duplicate column: age");
        assertEquals(new BoundAlterAddColumn("users", new Column("c", Type.BOOLEAN, true)),
                analyze("ALTER TABLE users ADD COLUMN c BOOLEAN"));
        assertCatalogUnchanged();
    }

    // (4) INSERT

    @Test
    void insertFullRows() {
        BoundInsert b = assertInstanceOf(BoundInsert.class,
                analyze("INSERT INTO users VALUES (1,'Ada',30,10),(1000,'Zoe',30,NULL)"));
        assertEquals("users", b.table());
        assertEquals(2, b.rows().size());
        assertArrayEquals(new Object[] {1L, "Ada", 30L, 10L}, b.rows().get(0));
        assertArrayEquals(new Object[] {1000L, "Zoe", 30L, null}, b.rows().get(1));
        assertCatalogUnchanged();
    }

    @Test
    void insertWithColumnListUsesSchemaOrder() {
        BoundInsert b = assertInstanceOf(BoundInsert.class,
                analyze("INSERT INTO users (name, id) VALUES ('Eve', 5)"));
        assertEquals(1, b.rows().size());
        assertArrayEquals(new Object[] {5L, "Eve", null, null}, b.rows().get(0));
    }

    @Test
    void insertErrors() {
        assertError("INSERT INTO users VALUES (1,'a')", "value count mismatch: expected 4 values, got 2");
        assertError("INSERT INTO users (id, name) VALUES (1)", "value count mismatch: expected 2 values, got 1");
        assertError("INSERT INTO users (id, x) VALUES (1, 2)", "no such column: x");
        assertError("INSERT INTO users (id, id) VALUES (1, 2)", "duplicate column: id");
        assertError("INSERT INTO users VALUES (1, 2, 3, 4)",
                "type mismatch: column name is TEXT but value is INTEGER");
        assertError("INSERT INTO users VALUES (1,'a',30,1),(2,'b',30,2),(3,'c','x',3)",
                "type mismatch: column age is INTEGER but value is TEXT");
        assertError("INSERT INTO n VALUES (NULL, 'x')", "null value in non-nullable column: id");
        assertError("INSERT INTO n (v) VALUES ('x')", "null value in non-nullable column: id");
        assertError("INSERT INTO nope (x) VALUES ('a')", "no such table: nope");
        assertCatalogUnchanged();
    }

    @Test
    void boundInsertMakesDeepCopy() {
        Object[] row = {1L, "a", null, null};
        List<Object[]> rows = new ArrayList<>();
        rows.add(row);
        BoundInsert b = new BoundInsert("users", rows);
        row[0] = 99L;
        rows.add(new Object[] {2L, "b", null, null});
        assertEquals(1, b.rows().size());
        assertArrayEquals(new Object[] {1L, "a", null, null}, b.rows().get(0));
        assertThrows(UnsupportedOperationException.class, () -> b.rows().add(new Object[0]));
    }

    // (5) UPDATE

    @Test
    void updateBindsColumnsValuesAndWhere() {
        BoundUpdate b = assertInstanceOf(BoundUpdate.class,
                analyze("UPDATE users SET age = 23 WHERE id = 4"));
        assertEquals("users", b.table());
        assertArrayEquals(new int[] {2}, b.columns());
        assertArrayEquals(new Object[] {23L}, b.values());
        assertEquals(new BoundComparison(BinaryOp.EQ,
                new BoundColumn(0, 0, Type.INTEGER),
                new BoundLiteral(4L, Type.INTEGER)), b.where());
    }

    @Test
    void updateToNullInNullableColumn() {
        BoundUpdate b = assertInstanceOf(BoundUpdate.class, analyze("UPDATE users SET name = NULL"));
        assertArrayEquals(new int[] {1}, b.columns());
        assertArrayEquals(new Object[] {null}, b.values());
        assertNull(b.where());
    }

    @Test
    void updateErrors() {
        assertError("UPDATE users SET age = 'x' WHERE id = 1",
                "type mismatch: column age is INTEGER but value is TEXT");
        assertError("UPDATE users SET nope = 1", "no such column: nope");
        assertError("UPDATE users SET age = 1, age = 2", "duplicate column: age");
        assertError("UPDATE n SET id = NULL", "null value in non-nullable column: id");
        assertError("UPDATE users SET age = 1 WHERE age > 'hi'",
                "type mismatch: cannot compare INTEGER with TEXT");
        assertError("UPDATE nope SET a = 1", "no such table: nope");
        assertCatalogUnchanged();
    }

    @Test
    void boundUpdateRejectsLengthMismatchAndClones() {
        assertThrows(IllegalArgumentException.class,
                () -> new BoundUpdate("users", new int[] {1, 2}, new Object[] {1L}, null));
        int[] cols = {2};
        Object[] vals = {5L};
        BoundUpdate b = new BoundUpdate("users", cols, vals, null);
        cols[0] = 0;
        vals[0] = 7L;
        assertArrayEquals(new int[] {2}, b.columns());
        assertArrayEquals(new Object[] {5L}, b.values());
    }

    // (6) DELETE

    @Test
    void delete() {
        assertEquals(new BoundDelete("users", null), analyze("DELETE FROM users"));
        assertError("DELETE FROM users WHERE nope = 1", "no such column: nope");
        assertError("DELETE FROM nope", "no such table: nope");
        assertCatalogUnchanged();
    }

    // (7) SELECT

    @Test
    void selectStar() {
        BoundSelect b = assertInstanceOf(BoundSelect.class, analyze("SELECT * FROM users"));
        assertEquals("users", b.table());
        assertArrayEquals(new int[] {0, 1, 2, 3}, b.projection());
        assertEquals(List.of("id", "name", "age", "city_id"), b.columnNames());
        assertNull(b.where());
    }

    @Test
    void selectColumns() {
        BoundSelect b = assertInstanceOf(BoundSelect.class, analyze("SELECT age, name FROM users"));
        assertArrayEquals(new int[] {2, 1}, b.projection());
        assertEquals(List.of("age", "name"), b.columnNames());

        BoundSelect dup = assertInstanceOf(BoundSelect.class, analyze("SELECT name, name FROM users"));
        assertArrayEquals(new int[] {1, 1}, dup.projection());
        assertEquals(List.of("name", "name"), dup.columnNames());
    }

    @Test
    void selectErrors() {
        assertError("SELECT nope FROM users", "no such column: nope");
        assertError("SELECT * FROM nope", "no such table: nope");
        assertError("SELECT * FROM users WHERE age > 'hi'", "type mismatch: cannot compare INTEGER with TEXT");
        assertError("SELECT * FROM users WHERE age", "type mismatch: expected BOOLEAN but got INTEGER");
        assertCatalogUnchanged();
    }

    @Test
    void boundSelectRejectsLengthMismatchAndClones() {
        assertThrows(IllegalArgumentException.class,
                () -> new BoundSelect("users", new int[] {0, 1}, List.of("id"), null));
        int[] proj = {0};
        BoundSelect b = new BoundSelect("users", proj, List.of("id"), null);
        proj[0] = 3;
        assertArrayEquals(new int[] {0}, b.projection());
    }

    // (8) Analyzer ne mutira Catalog

    @Test
    void analyzerNeverMutatesCatalog() {
        String[] all = {
            "CREATE TABLE t (a INTEGER NOT NULL, b VARCHAR)",
            "CREATE TABLE users (x INTEGER)",
            "CREATE TABLE t (a INTEGER, a TEXT)",
            "DROP TABLE nope",
            "DROP TABLE IF EXISTS nope",
            "DROP TABLE users",
            "ALTER TABLE nope ADD COLUMN c INTEGER",
            "ALTER TABLE users ADD COLUMN c INTEGER NOT NULL",
            "ALTER TABLE users ADD COLUMN age TEXT",
            "ALTER TABLE users ADD COLUMN c BOOLEAN",
            "INSERT INTO users VALUES (1,'Ada',30,10),(1000,'Zoe',30,NULL)",
            "INSERT INTO users (name, id) VALUES ('Eve', 5)",
            "INSERT INTO users VALUES (1,'a')",
            "INSERT INTO n VALUES (NULL, 'x')",
            "UPDATE users SET age = 23 WHERE id = 4",
            "UPDATE users SET name = NULL",
            "DELETE FROM users",
            "SELECT * FROM users",
            "SELECT age, name FROM users",
        };
        for (String sql : all) {
            try {
                analyze(sql);
            } catch (AnalysisException ignored) {
                // greške su očekivane za dio naredbi; bitno je samo da Catalog ostane isti
            }
        }
        assertCatalogUnchanged();
    }

    // (9) bez cache-a

    @Test
    void bindsAgainstCurrentCatalogOnEveryCall() {
        BoundSelect before = assertInstanceOf(BoundSelect.class, analyze("SELECT * FROM users"));
        assertEquals(4, before.projection().length);
        catalog.addColumn("users", new Column("c", Type.BOOLEAN, true));
        BoundSelect after = assertInstanceOf(BoundSelect.class, analyze("SELECT * FROM users"));
        assertEquals(5, after.projection().length);
        assertEquals(List.of("id", "name", "age", "city_id", "c"), after.columnNames());
    }
}
