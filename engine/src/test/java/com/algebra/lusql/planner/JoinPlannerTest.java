package com.algebra.lusql.planner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.analyzer.BoundLogical;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JoinPlannerTest {

    /** Dekorator koji broji scan() pozive. */
    private static final class CountingStorage implements StorageEngine {
        final StorageEngine d;
        final AtomicInteger scans = new AtomicInteger();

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
            return d.scan(t);
        }
    }

    private Catalog catalog;
    private StorageEngine storage;
    private Analyzer analyzer;
    private Executor executor;
    private Planner planner;

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    private BoundSelect bound(String sql) {
        return (BoundSelect) analyzer.analyze(Parser.parse(sql));
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        storage = new InMemoryStorage(catalog);
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, storage);
        planner = new Planner(catalog, storage);
        run("CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        run("CREATE TABLE cities(id INTEGER, name TEXT)");
        run("CREATE TABLE orders(id INTEGER, user_id INTEGER, total INTEGER)");
        run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
        run("INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')");
        run("INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)");
    }

    private static List<String> multiset(Result r) {
        List<String> l = new ArrayList<>();
        for (Object[] row : r.rows()) {
            l.add(Arrays.asList(row).toString());
        }
        Collections.sort(l);
        return l;
    }

    private static List<String> expected(String... rows) {
        List<String> l = new ArrayList<>(Arrays.asList(rows));
        Collections.sort(l);
        return l;
    }

    private static final String Q3 = "SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
            + "JOIN orders o ON o.user_id = u.id";

    private static final List<String> Q3_ROWS = expected("[Ada, Zagreb, 50]", "[Ada, Zagreb, 20]", "[Cy, Split, 99]");

    // (1)
    @Test
    void case1_joinOrder() {
        assertArrayEquals(new int[] {0, 2, 1}, planner.joinOrder(bound(Q3)));
        assertArrayEquals(new int[] {1, 0},
                planner.joinOrder(bound("SELECT * FROM cities c JOIN users u ON u.city_id = c.id")));
        assertArrayEquals(new int[] {0, 1},
                planner.joinOrder(bound("SELECT * FROM orders o JOIN users u ON o.user_id = u.id")));
        assertArrayEquals(new int[] {0}, planner.joinOrder(bound("SELECT * FROM users")));
    }

    // (2)
    @Test
    void case2_connectivity() {
        run("CREATE TABLE a(x INTEGER)");
        run("CREATE TABLE b(x INTEGER, y INTEGER)");
        run("CREATE TABLE c(y INTEGER)");
        run("INSERT INTO a VALUES (1),(2),(3),(4),(5)");
        run("INSERT INTO b VALUES (1, 7)");
        run("INSERT INTO c VALUES (1),(2),(3),(4),(5),(6),(7),(8),(9),(10)");
        String sql = "SELECT * FROM a JOIN b ON a.x = b.x JOIN c ON b.y = c.y";
        assertArrayEquals(new int[] {2, 1, 0}, planner.joinOrder(bound(sql)));
        Result r = run(sql);
        assertEquals(List.of("x", "x", "y", "y"), r.columns());
        assertEquals(1, r.rows().size());
        assertArrayEquals(new Object[] {1L, 1L, 7L, 7L}, r.rows().get(0));
    }

    // (3)
    @Test
    void case3_canonicalLayoutAfterReorder() {
        Result r = run("SELECT * FROM cities c JOIN users u ON u.city_id = c.id");
        assertEquals(List.of("id", "name", "id", "name", "age", "city_id"), r.columns());
        assertEquals(expected("[10, Zagreb, 1, Ada, 30, 10]", "[10, Zagreb, 2, Ben, null, 10]",
                "[20, Split, 3, Cy, 40, 20]"), multiset(r));
        boolean found = false;
        for (Object[] row : r.rows()) {
            if (Arrays.equals(row, new Object[] {10L, "Zagreb", 1L, "Ada", 30L, 10L})) {
                found = true;
            }
        }
        assertTrue(found);
    }

    // (4)
    @Test
    void case4_threeTables() {
        Result r = run(Q3);
        assertEquals(List.of("name", "name", "total"), r.columns());
        assertEquals(Q3_ROWS, multiset(r));
    }

    // (5)
    @Test
    void case5_orderIndependence() {
        String[][] tabs = {{"users u", "u"}, {"cities c", "c"}, {"orders o", "o"}};
        String[][] preds = {{"u.city_id = c.id", "u", "c"}, {"o.user_id = u.id", "o", "u"}};
        int[][] perms = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        for (int[] p : perms) {
            String x = tabs[p[0]][1];
            String y = tabs[p[1]][1];
            List<String> on1 = new ArrayList<>();
            List<String> on2 = new ArrayList<>();
            for (String[] pr : preds) {
                boolean visible1 = (pr[1].equals(x) || pr[1].equals(y)) && (pr[2].equals(x) || pr[2].equals(y));
                (visible1 ? on1 : on2).add(pr[0]);
            }
            String sql = "SELECT u.name, c.name, o.total FROM " + tabs[p[0]][0]
                    + " JOIN " + tabs[p[1]][0] + " ON " + onText(on1)
                    + " JOIN " + tabs[p[2]][0] + " ON " + onText(on2);
            Result r = run(sql);
            assertEquals(List.of("name", "name", "total"), r.columns(), sql);
            assertEquals(Q3_ROWS, multiset(r), sql);
        }
    }

    private static String onText(List<String> preds) {
        return preds.isEmpty() ? "TRUE" : String.join(" AND ", preds);
    }

    // (6)
    @Test
    void case6_whereAcrossTwoTables() {
        assertEquals(expected("[Ada, Zagreb, 50]"),
                multiset(run(Q3 + " WHERE c.name = 'Zagreb' AND o.total > 30")));
        assertEquals(expected("[Cy, Split, 99]"), multiset(run(Q3 + " WHERE u.age > 35")));
    }

    // (7)
    @Test
    void case7_conjunctsInOn() {
        assertEquals(expected("[Cy, Split]"), multiset(run(
                "SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id AND u.age > 35")));
        assertEquals(expected("[Ada, 50]", "[Ada, 20]"), multiset(run(
                "SELECT u.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
                        + "JOIN orders o ON o.user_id = u.id AND c.id = 10")));
        assertEquals(0, run("SELECT u.name FROM users u JOIN cities c ON NULL").rows().size());
        assertEquals(12, run("SELECT u.name, c.name FROM users u JOIN cities c ON TRUE").rows().size());
        Result r = run("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id OR u.city_id IS NULL");
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split]",
                "[Zoe, Zagreb]", "[Zoe, Split]", "[Zoe, Rijeka]"), multiset(r));
    }

    // (8)
    @Test
    void case8_nullKeyInMiddleOfChain() {
        Result r = run("SELECT u.name, o.total FROM orders o JOIN users u ON o.user_id = u.id "
                + "JOIN cities c ON c.id = u.city_id");
        assertEquals(expected("[Ada, 50]", "[Ada, 20]", "[Cy, 99]"), multiset(r));
    }

    // (9)
    @Test
    void case9_boundExprs() {
        assertTrue(BoundExprs.conjuncts(null).isEmpty());
        BoundExpr a = new BoundComparison(BinaryOp.EQ, new BoundColumn(0, 0, Type.INTEGER),
                new BoundLiteral(1L, Type.INTEGER));
        BoundExpr b = new BoundComparison(BinaryOp.GT, new BoundColumn(1, 4, Type.INTEGER),
                new BoundLiteral(2L, Type.INTEGER));
        BoundExpr c = new BoundComparison(BinaryOp.LT, new BoundColumn(0, 2, Type.INTEGER),
                new BoundLiteral(3L, Type.INTEGER));
        BoundExpr d = new BoundComparison(BinaryOp.NE, new BoundColumn(2, 6, Type.INTEGER),
                new BoundLiteral(4L, Type.INTEGER));
        BoundExpr cOrD = new BoundLogical(BinaryOp.OR, c, d);
        BoundExpr e = new BoundLogical(BinaryOp.AND, new BoundLogical(BinaryOp.AND, a, b), cOrD);
        assertEquals(List.of(a, b, cOrD), BoundExprs.conjuncts(e));

        assertEquals(Set.of(0, 2), BoundExprs.sources(new BoundComparison(BinaryOp.EQ,
                new BoundColumn(0, 3, Type.INTEGER), new BoundColumn(2, 7, Type.INTEGER))));
        assertTrue(BoundExprs.sources(new BoundLiteral(1L, Type.INTEGER)).isEmpty());

        int[] map = {8, 7, 6, 5, 4, 3, 2, 1, 0};
        assertEquals(new BoundColumn(2, map[7], Type.INTEGER),
                BoundExprs.remap(new BoundColumn(2, 7, Type.INTEGER), map));
        assertEquals(new BoundComparison(BinaryOp.EQ, new BoundColumn(0, 5, Type.INTEGER),
                new BoundLiteral(1L, Type.INTEGER)),
                BoundExprs.remap(new BoundComparison(BinaryOp.EQ, new BoundColumn(0, 3, Type.INTEGER),
                        new BoundLiteral(1L, Type.INTEGER)), map));

        assertNull(BoundExprs.and(List.of()));
        assertSame(a, BoundExprs.and(List.of(a)));
        assertEquals(new BoundLogical(BinaryOp.AND, new BoundLogical(BinaryOp.AND, a, b), c),
                BoundExprs.and(List.of(a, b, c)));
    }

    // (10)
    @Test
    void case10_singleTableOneScan() {
        Catalog c = new Catalog();
        CountingStorage counting = new CountingStorage(new InMemoryStorage(c));
        catalog = c;
        storage = counting;
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, storage);
        run("CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
        counting.scans.set(0);
        Result r = run("SELECT name FROM users WHERE age > 30");
        assertEquals(1, r.rows().size());
        assertArrayEquals(new Object[] {"Cy"}, r.rows().get(0));
        assertEquals(1, counting.scans.get());
    }
}
