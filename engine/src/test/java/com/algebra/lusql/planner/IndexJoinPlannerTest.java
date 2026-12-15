package com.algebra.lusql.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.IndexLookup;
import com.algebra.lusql.executor.IndexNestedLoopJoin;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.executor.SeqScan;
import com.algebra.lusql.index.HashIndex;
import com.algebra.lusql.index.Index;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IndexJoinPlannerTest {

    private static final String[] FIXTURE = {
        "CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)",
        "CREATE TABLE cities(id INTEGER, name TEXT)",
        "CREATE TABLE orders(id INTEGER, user_id INTEGER, total INTEGER)",
        "INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)",
        "INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')",
        "INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)",
    };

    private static final String Q1 = "SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id";

    private static final String Q3 = "SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
            + "JOIN orders o ON o.user_id = u.id";

    private static final String NLJ_PLAN = "Project\n└─ Project\n   └─ NestedLoopJoin\n"
            + "      ├─ SeqScan(users)\n      └─ SeqScan(cities)";

    private Catalog catalog;
    private IndexedStorage store;
    private Analyzer analyzer;
    private Executor executor;
    private Planner planner;
    private Planner seqPlanner;

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        store = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, store);
        planner = new Planner(catalog, store);
        seqPlanner = new Planner(catalog, store, false);
        for (String sql : FIXTURE) {
            run(sql);
        }
    }

    // ---- pomoćne metode ------------------------------------------------------------------

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    private BoundSelect bound(String sql) {
        return (BoundSelect) analyzer.analyze(Parser.parse(sql));
    }

    private static List<Object[]> drain(Operator op) {
        List<Object[]> out = new ArrayList<>();
        op.open();
        try {
            Object[] row;
            while ((row = op.next()) != null) {
                out.add(row);
            }
        } finally {
            op.close();
        }
        return out;
    }

    private static List<String> multiset(List<Object[]> rows) {
        List<String> l = new ArrayList<>();
        for (Object[] r : rows) {
            l.add(Arrays.asList(r).toString());
        }
        Collections.sort(l);
        return l;
    }

    private static List<String> expected(String... rows) {
        List<String> l = new ArrayList<>(Arrays.asList(rows));
        Collections.sort(l);
        return l;
    }

    private List<String> rows(Planner p, String sql) {
        return multiset(drain(p.plan(bound(sql))));
    }

    private void assertSameAsSeq(String sql) {
        List<String> viaPlanner = rows(planner, sql);
        assertEquals(rows(seqPlanner, sql), viaPlanner, sql);
        assertEquals(multiset(run(sql).rows()), viaPlanner, sql);
    }

    private static String onText(List<String> preds) {
        return preds.isEmpty() ? "TRUE" : String.join(" AND ", preds);
    }

    /** Dekorator koji broji next() pozive djeteta. */
    private static final class CountingOp implements Operator {
        final Operator d;
        int nexts;

        CountingOp(Operator d) {
            this.d = d;
        }

        public void open() { d.open(); }
        public Object[] next() {
            nexts++;
            return d.next();
        }
        public void close() { d.close(); }
    }

    // ---- (1) HASH indeks na unutarnjoj strani --------------------------------------------

    @Test
    void case1HashLookupOnInnerSide() {
        assertEquals("OK", run("CREATE INDEX idx_cities_id ON cities(id) USING HASH").render());
        assertEquals("Project\n└─ Project\n   └─ IndexNestedLoopJoin\n      ├─ SeqScan(users)\n"
                + "      └─ IndexLookup(cities, idx_cities_id, id = ?)", planner.explain(bound(Q1)));
        List<String> expect = expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split]");
        assertEquals(expect, rows(planner, Q1));
        assertEquals(rows(seqPlanner, Q1), rows(planner, Q1));
        assertEquals(expect, multiset(run(Q1).rows()));
        assertEquals(NLJ_PLAN, seqPlanner.explain(bound(Q1)));
    }

    // ---- (2) bez indeksa, BTREE, HASH ispred BTREE ---------------------------------------

    @Test
    void case2IndexKindSelection() {
        assertEquals(NLJ_PLAN, planner.explain(bound(Q1)));
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split]"), rows(planner, Q1));

        run("CREATE INDEX idx_cities_id_bt ON cities(id) USING BTREE");
        assertEquals("Project\n└─ Project\n   └─ IndexNestedLoopJoin\n      ├─ SeqScan(users)\n"
                + "      └─ IndexLookup(cities, idx_cities_id_bt, id = ?)", planner.explain(bound(Q1)));
        assertSameAsSeq(Q1);

        // HASH stvoren nakon BTREE i dalje ima prednost
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");
        assertEquals("Project\n└─ Project\n   └─ IndexNestedLoopJoin\n      ├─ SeqScan(users)\n"
                + "      └─ IndexLookup(cities, idx_cities_id, id = ?)", planner.explain(bound(Q1)));
        assertSameAsSeq(Q1);

        // seqPlanner nikad ne radi lookup
        assertEquals(NLJ_PLAN, seqPlanner.explain(bound(Q1)));
    }

    // ---- (3) tri tablice ---------------------------------------------------------------------

    @Test
    void case3ThreeTables() {
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");
        run("CREATE INDEX idx_orders_user ON orders(user_id) USING BTREE");
        assertEquals("Project\n└─ Project\n   └─ IndexNestedLoopJoin\n      ├─ IndexNestedLoopJoin\n"
                + "      │  ├─ SeqScan(users)\n      │  └─ IndexLookup(orders, idx_orders_user, user_id = ?)\n"
                + "      └─ IndexLookup(cities, idx_cities_id, id = ?)", planner.explain(bound(Q3)));
        List<String> expect = expected("[Ada, Zagreb, 50]", "[Ada, Zagreb, 20]", "[Cy, Split, 99]");
        assertEquals(expect, rows(planner, Q3));
        assertSameAsSeq(Q3);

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
            assertEquals(expect, rows(planner, sql), sql);
            assertSameAsSeq(sql);
        }
    }

    // ---- (4) oblici ON-a koji (ne) pokreću lookup ----------------------------------------

    @Test
    void case4OnShapes() {
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");

        String withAnd = Q1 + " AND u.age > 35";
        assertTrue(planner.explain(bound(withAnd)).contains("IndexLookup(cities, idx_cities_id, id = ?)"));
        assertEquals(expected("[Cy, Split]"), rows(planner, withAnd));
        assertSameAsSeq(withAnd);

        String withOr = Q1 + " OR u.city_id IS NULL";
        String orPlan = planner.explain(bound(withOr));
        assertTrue(orPlan.contains("NestedLoopJoin"), orPlan);
        assertFalse(orPlan.contains("Index"), orPlan);
        assertEquals(6, rows(planner, withOr).size());
        assertSameAsSeq(withOr);

        for (String sql : new String[] {
            "SELECT u.name, c.name FROM users u JOIN cities c ON c.id = 10",
            "SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id <> c.id",
        }) {
            String plan = planner.explain(bound(sql));
            assertTrue(plan.contains("NestedLoopJoin"), plan);
            assertFalse(plan.contains("Index"), plan);
            assertSameAsSeq(sql);
        }
    }

    // ---- (5) self-join ------------------------------------------------------------------------

    @Test
    void case5SelfJoin() {
        run("CREATE INDEX idx_users_city ON users(city_id) USING HASH");
        String sql = "SELECT a.name, b.name FROM users a JOIN users b ON a.city_id = b.city_id";
        assertTrue(planner.explain(bound(sql)).contains("IndexLookup(users, idx_users_city, city_id = ?)"),
                planner.explain(bound(sql)));
        assertEquals(expected("[Ada, Ada]", "[Ada, Ben]", "[Ben, Ada]", "[Ben, Ben]", "[Cy, Cy]"),
                rows(planner, sql));
        assertSameAsSeq(sql);
    }

    // ---- (6) sinkronizacija nakon mutacija -----------------------------------------------

    @Test
    void case6SyncAfterMutations() {
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");
        assertSameAsSeq(Q1);
        for (String sql : new String[] {
            "DELETE FROM cities WHERE id = 20",
            "INSERT INTO cities VALUES (20, 'Split2')",
            "UPDATE users SET city_id = 30 WHERE id = 1000",
            "UPDATE cities SET id = 40 WHERE id = 30",
        }) {
            run(sql);
            assertTrue(planner.explain(bound(Q1)).contains("IndexLookup(cities, idx_cities_id, id = ?)"), sql);
            assertSameAsSeq(Q1);
            store.verify("cities");
        }
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split2]"), rows(planner, Q1));
    }

    // ---- (7) DROP pa CREATE --------------------------------------------------------------------

    @Test
    void case7DropThenCreate() {
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");
        run("DROP TABLE cities");
        run("CREATE TABLE cities (id INTEGER, name TEXT)");
        run("INSERT INTO cities VALUES (10, 'Zagreb')");
        assertEquals(NLJ_PLAN, planner.explain(bound(Q1)));
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]"), rows(planner, Q1));
        assertSameAsSeq(Q1);
    }

    // ---- (8) operatori izravno -------------------------------------------------------------

    private IndexLookup citiesLookup() {
        IndexDef def = catalog.index("idx_cities_id");
        Index idx = store.index("idx_cities_id").orElseThrow();
        return new IndexLookup(store, def, idx, 0);
    }

    private static BoundExpr usersCitiesOn() {
        return new BoundComparison(BinaryOp.EQ, new BoundColumn(0, 3, Type.INTEGER),
                new BoundColumn(1, 4, Type.INTEGER));
    }

    @Test
    void case8Operators() {
        run("CREATE INDEX idx_cities_id ON cities(id) USING HASH");

        IndexNestedLoopJoin join = new IndexNestedLoopJoin(new SeqScan(store, "users"), citiesLookup(), 3,
                usersCitiesOn());
        assertThrows(IllegalStateException.class, join::next);
        List<String> first = multiset(drain(join));
        assertEquals(expected("[1, Ada, 30, 10, 10, Zagreb]", "[2, Ben, null, 10, 10, Zagreb]",
                "[3, Cy, 40, 20, 20, Split]"), first);
        assertEquals(first, multiset(drain(join)));
        assertThrows(IllegalStateException.class, join::next); // nakon close()
        assertEquals("IndexNestedLoopJoin", join.label());
        assertEquals(2, join.children().size());
        assertEquals("IndexLookup(cities, idx_cities_id, id = ?)", join.children().get(1).label());
        assertEquals("SeqScan(users)", join.children().get(0).label());

        IndexLookup lookup = citiesLookup();
        assertThrows(IllegalStateException.class, lookup::open);
        assertThrows(IllegalStateException.class, lookup::next);
        lookup.bind(null);
        assertEquals(0, drain(lookup).size());
        lookup.bind(10L);
        List<Object[]> zg = drain(lookup);
        assertEquals(1, zg.size());
        assertEquals(List.of(10L, "Zagreb"), Arrays.asList(zg.get(0)));
        assertEquals(1, drain(lookup).size()); // re-open s istim ključem
        lookup.bind(99L);
        assertEquals(0, drain(lookup).size());

        // streaming: lijeva strana se ne materijalizira
        CountingOp counting = new CountingOp(new SeqScan(store, "users"));
        IndexNestedLoopJoin streaming = new IndexNestedLoopJoin(counting, citiesLookup(), 3, usersCitiesOn());
        streaming.open();
        assertTrue(streaming.next() != null);
        assertEquals(1, counting.nexts);
        streaming.close();

        // zastarjeli unos je glasna greška
        run("DELETE FROM cities WHERE id = 20");
        IndexDef staleDef = new IndexDef("idx_stale", "cities", "id", IndexKind.HASH);
        HashIndex h = new HashIndex();
        h.insert(20L, new RID(1)); // slot 1 (Split) je obrisan
        IndexLookup stale = new IndexLookup(store, staleDef, h, 0);
        stale.bind(20L);
        stale.open();
        IllegalStateException e = assertThrows(IllegalStateException.class, stale::next);
        assertEquals("stale index entry: idx_stale -> cities#1", e.getMessage());
        stale.close();
        HashIndex wrong = new HashIndex();
        wrong.insert(30L, new RID(0)); // slot 0 je Zagreb (id = 10)
        IndexLookup mismatch = new IndexLookup(store, staleDef, wrong, 0);
        mismatch.bind(30L);
        mismatch.open();
        IllegalStateException e2 = assertThrows(IllegalStateException.class, mismatch::next);
        assertTrue(e2.getMessage().startsWith("stale index entry: "), e2.getMessage());
        mismatch.close();
    }
}
