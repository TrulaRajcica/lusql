package com.algebra.lusql.executor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExecutorSelectTest {

    /** Dekorator koji broji scan() pozive i next() pozive na iteratorima. */
    private static final class CountingStorage implements StorageEngine {
        final StorageEngine d;
        final AtomicInteger scans = new AtomicInteger();
        final AtomicInteger nexts = new AtomicInteger();

        CountingStorage(StorageEngine d) {
            this.d = d;
        }

        public void createTable(String t) { d.createTable(t); }
        public void dropTable(String t) { d.dropTable(t); }
        public RID insert(String t, Object[] r) { return d.insert(t, r); }
        public Object[] get(String t, RID rid) { return d.get(t, rid); }
        public void delete(String t, RID rid) { d.delete(t, rid); }
        public void update(String t, RID rid, Object[] r) { d.update(t, rid, r); }

        public Iterator<Row> scan(String t) {
            scans.incrementAndGet();
            Iterator<Row> in = d.scan(t);
            return new Iterator<>() {
                public boolean hasNext() { return in.hasNext(); }
                public Row next() {
                    nexts.incrementAndGet();
                    return in.next();
                }
            };
        }
    }

    private Catalog catalog;
    private CountingStorage storage;
    private Analyzer analyzer;
    private Executor executor;

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        storage = new CountingStorage(new InMemoryStorage(catalog));
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, storage);
        run("CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),"
                + "(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
    }

    private List<String> names(String where) {
        List<String> out = new ArrayList<>();
        for (Object[] r : run("SELECT name FROM users WHERE " + where).rows()) {
            out.add((String) r[0]);
        }
        return out;
    }

    @Test
    void case1FilterAndRender() {
        Result r = run("SELECT name, age FROM users WHERE age > 30");
        assertEquals(Result.Kind.ROWS, r.kind());
        assertEquals(List.of("name", "age"), r.columns());
        assertEquals(1, r.rows().size());
        assertArrayEquals(new Object[] {"Cy", 40L}, r.rows().get(0));
        assertEquals("name | age\n-----+----\nCy   | 40\n(1 row)", r.render());
    }

    @Test
    void case2SelectStar() {
        Result r = run("SELECT * FROM users");
        assertEquals(List.of("id", "name", "age", "city_id"), r.columns());
        List<Object[]> rows = r.rows();
        assertEquals(4, rows.size());
        assertArrayEquals(new Object[] {1L, "Ada", 30L, 10L}, rows.get(0));
        assertArrayEquals(new Object[] {2L, "Ben", null, 10L}, rows.get(1));
        assertArrayEquals(new Object[] {3L, "Cy", 40L, 20L}, rows.get(2));
        assertArrayEquals(new Object[] {1000L, "Zoe", 30L, null}, rows.get(3));
    }

    @Test
    void case3ReorderAndDuplicate() {
        Result r = run("SELECT age, name FROM users WHERE id = 1");
        assertEquals(List.of("age", "name"), r.columns());
        assertArrayEquals(new Object[] {30L, "Ada"}, r.rows().get(0));
        Result d = run("SELECT name, name FROM users WHERE id = 1");
        assertEquals(List.of("name", "name"), d.columns());
        assertArrayEquals(new Object[] {"Ada", "Ada"}, d.rows().get(0));
    }

    @Test
    void case4Where() {
        assertEquals(List.of("Ada", "Zoe"), names("age = 30"));
        assertEquals(List.of("Cy"), names("age <> 30"));
        assertEquals(List.of("Cy"), names("NOT age = 30"));
        assertEquals(List.of("Ben"), names("age IS NULL"));
        assertEquals(List.of("Ada"), names("age > 20 AND city_id = 10"));
        assertEquals(List.of("Ada", "Cy", "Zoe"), names("age = 30 OR city_id = 20"));
        assertEquals(List.of("Ada", "Cy"), names("age = 40 OR age = 30 AND city_id = 10"));
        assertEquals(List.of("Ada"), names("(age = 40 OR age = 30) AND city_id = 10"));
        assertEquals(List.of("Cy", "Zoe"), names("name >= 'Cy'"));
        assertEquals(List.of("Ada"), names("name < 'Ben'"));
        assertEquals(List.of("Ada", "Zoe"), names("age <= 30"));
        assertEquals(List.of("Zoe"), names("id = 1000"));
        assertEquals(List.of(), names("id = 999"));
        assertTrue(run("SELECT name FROM users WHERE id = 999").render().endsWith("(0 rows)"));
    }

    @Test
    void case5AnalysisErrorDoesNotScan() {
        assertThrows(AnalysisException.class, () -> run("SELECT * FROM users WHERE age > 'hi'"));
        assertEquals(0, storage.scans.get());
    }

    @Test
    void case6Operators() {
        SeqScan scan = new SeqScan(storage, "users");
        assertThrows(IllegalStateException.class, scan::next);
        for (int round = 0; round < 2; round++) {
            scan.open();
            int n = 0;
            while (scan.next() != null) {
                n++;
            }
            assertEquals(4, n);
            scan.close();
        }
        assertThrows(IllegalStateException.class, scan::next);

        BoundComparison pred = new BoundComparison(BinaryOp.GT, new BoundColumn(0, 2, Type.INTEGER),
                new BoundLiteral(30L, Type.INTEGER));
        Filter f = new Filter(new SeqScan(storage, "users"), pred);
        assertThrows(IllegalStateException.class, f::next);
        f.open();
        Object[] row = f.next();
        assertNotNull(row);
        assertEquals("Cy", row[1]);
        assertNull(f.next());
        f.close();
        assertThrows(IllegalStateException.class, f::next);

        Project p = new Project(new SeqScan(storage, "users"), new int[] {1, 0});
        p.open();
        Object[] pr = p.next();
        assertEquals(2, pr.length);
        assertArrayEquals(new Object[] {"Ada", 1L}, pr);
        p.close();
    }

    @Test
    void case7Streaming() {
        BoundComparison pred = new BoundComparison(BinaryOp.EQ, new BoundColumn(0, 0, Type.INTEGER),
                new BoundLiteral(1L, Type.INTEGER));
        Operator tree = new Project(new Filter(new SeqScan(storage, "users"), pred), new int[] {1});
        int before = storage.nexts.get();
        tree.open();
        Object[] row = tree.next();
        assertArrayEquals(new Object[] {"Ada"}, row);
        assertEquals(1, storage.nexts.get() - before);
        tree.close();
    }

    @Test
    void case8DmlAndAlterReflected() {
        run("DELETE FROM users WHERE id = 2");
        run("UPDATE users SET age = 41 WHERE id = 3");
        List<Object[]> rows = run("SELECT * FROM users").rows();
        assertEquals(3, rows.size());
        assertArrayEquals(new Object[] {3L, "Cy", 41L, 20L}, rows.get(1));
        run("ALTER TABLE users ADD COLUMN c BOOLEAN");
        Result r = run("SELECT * FROM users");
        assertEquals(5, r.columns().size());
        for (Object[] row : r.rows()) {
            assertEquals(5, row.length);
            assertNull(row[4]);
        }
    }
}
