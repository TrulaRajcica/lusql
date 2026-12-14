package com.algebra.lusql.executor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExecutorDmlTest {

    private Catalog catalog;
    private InMemoryStorage storage;
    private Analyzer analyzer;
    private Executor executor;
    private Result setupCreate;
    private Result setupInsert;

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    private List<Row> scan(String table) {
        List<Row> out = new ArrayList<>();
        Iterator<Row> it = storage.scan(table);
        while (it.hasNext()) {
            out.add(it.next());
        }
        return out;
    }

    private void assertSame(List<Row> a, List<Row> b) {
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(a.get(i).rid(), b.get(i).rid());
            assertArrayEquals(a.get(i).values(), b.get(i).values());
        }
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        storage = new InMemoryStorage(catalog);
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, storage);
        setupCreate = run("CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        setupInsert = run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),"
                + "(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
    }

    @Test
    void case1Setup() {
        assertEquals("OK", setupCreate.render());
        assertEquals("4 rows inserted", setupInsert.render());
        List<Row> rows = scan("users");
        assertEquals(4, rows.size());
        assertArrayEquals(new Object[] {1L, "Ada", 30L, 10L}, rows.get(0).values());
        assertArrayEquals(new Object[] {2L, "Ben", null, 10L}, rows.get(1).values());
        assertArrayEquals(new Object[] {3L, "Cy", 40L, 20L}, rows.get(2).values());
        assertArrayEquals(new Object[] {1000L, "Zoe", 30L, null}, rows.get(3).values());
    }

    @Test
    void case2BasicDml() {
        assertEquals("1 row inserted", run("INSERT INTO users VALUES (4,'Dee',22,20)").render());
        assertEquals("1 row updated", run("UPDATE users SET age = 23 WHERE id = 4").render());
        assertArrayEquals(new Object[] {4L, "Dee", 23L, 20L}, scan("users").get(4).values());
        assertEquals("1 row deleted", run("DELETE FROM users WHERE id = 4").render());
        assertEquals(4, scan("users").size());
        assertEquals("0 rows updated", run("UPDATE users SET age = 1 WHERE id = 999").render());
        assertEquals("0 rows deleted", run("DELETE FROM users WHERE id = 999").render());
    }

    @Test
    void case3BigId() {
        assertEquals("1 row updated", run("UPDATE users SET age = 31 WHERE id = 1000").render());
        assertArrayEquals(new Object[] {1000L, "Zoe", 31L, null}, scan("users").get(3).values());
    }

    @Test
    void case4Null() {
        assertEquals("1 row updated", run("UPDATE users SET name = 'X' WHERE age <> 30").render());
        List<Row> rows = scan("users");
        assertEquals("Ada", rows.get(0).get(1));
        assertEquals("Ben", rows.get(1).get(1));
        assertEquals("X", rows.get(2).get(1));
        assertEquals("0 rows deleted", run("DELETE FROM users WHERE age = NULL").render());
        assertEquals("1 row deleted", run("DELETE FROM users WHERE age IS NULL").render());
        assertEquals(3, scan("users").size());
        assertFalse(scan("users").stream().anyMatch(r -> "Ben".equals(r.get(1))));
    }

    @Test
    void case5ValidateThenApply() {
        List<Row> before = scan("users");
        assertThrows(AnalysisException.class, () -> run("UPDATE users SET age = 'x' WHERE id = 1"));
        assertSame(before, scan("users"));
        assertThrows(AnalysisException.class,
                () -> run("INSERT INTO users VALUES (5,'E',1,1),(6,'F',2,2),(7,'G','bad',3)"));
        assertSame(before, scan("users"));
        assertThrows(AnalysisException.class, () -> run("UPDATE users SET age = 1 WHERE nope = 1"));
        assertSame(before, scan("users"));
        int cols = catalog.get("users").columns().size();
        assertThrows(AnalysisException.class, () -> run("CREATE TABLE users (x INTEGER)"));
        assertSame(before, scan("users"));
        assertEquals(cols, catalog.get("users").columns().size());
    }

    @Test
    void case6PartialInsert() {
        run("INSERT INTO users (id, name) VALUES (5, 'Eve')");
        assertArrayEquals(new Object[] {5L, "Eve", null, null}, scan("users").get(4).values());
    }

    @Test
    void case7RidStability() {
        List<Row> before = scan("users");
        run("DELETE FROM users WHERE id = 2");
        List<Row> after = scan("users");
        assertEquals(3, after.size());
        assertEquals(before.get(0).rid(), after.get(0).rid());
        assertEquals(before.get(2).rid(), after.get(1).rid());
        assertEquals(before.get(3).rid(), after.get(2).rid());
        RID cy = after.get(1).rid();
        run("UPDATE users SET age = 41 WHERE id = 3");
        List<Row> upd = scan("users");
        assertEquals(cy, upd.get(1).rid());
        assertEquals(41L, upd.get(1).get(2));
    }

    @Test
    void case8DeleteAll() {
        assertEquals("4 rows deleted", run("DELETE FROM users").render());
        assertEquals(0, scan("users").size());
        assertEquals("1 row inserted", run("INSERT INTO users VALUES (9,'N',1,1)").render());
        assertEquals(1, scan("users").size());
    }

    @Test
    void case9AlterAddColumn() {
        run("CREATE TABLE t (a INTEGER, b TEXT)");
        run("INSERT INTO t VALUES (1,'x')");
        assertEquals("OK", run("ALTER TABLE t ADD COLUMN c BOOLEAN").render());
        assertArrayEquals(new Object[] {1L, "x", null}, scan("t").get(0).values());
        run("INSERT INTO t VALUES (2,'y',TRUE)");
        assertArrayEquals(new Object[] {2L, "y", true}, scan("t").get(1).values());
    }

    @Test
    void case10DropTable() {
        run("CREATE TABLE t (a INTEGER, b TEXT)");
        run("INSERT INTO t VALUES (1,'x')");
        assertEquals("OK", run("DROP TABLE t").render());
        assertFalse(catalog.exists("t"));
        assertThrows(StorageException.class, () -> storage.scan("t"));
        run("CREATE TABLE t (a INTEGER)");
        assertEquals(0, scan("t").size());
        assertEquals("OK", run("DROP TABLE IF EXISTS nope").render());
        assertFalse(catalog.exists("nope"));
    }
}
