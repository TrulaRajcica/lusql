package com.algebra.lusql.planner;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundCreateIndex;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.IndexScan;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.index.HashIndex;
import com.algebra.lusql.index.Index;
import com.algebra.lusql.index.IndexCondition;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.index.SortedIndex;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IndexPlannerTest {

    private static final IndexDef ID_DEF = new IndexDef("idx_users_id", "users", "id", IndexKind.HASH);
    private static final IndexDef AGE_DEF = new IndexDef("idx_users_age", "users", "age", IndexKind.BTREE);

    private static final String[] FIXTURE = {
        "CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)",
        "CREATE TABLE cities(id INTEGER, name TEXT)",
        "CREATE TABLE orders(id INTEGER, user_id INTEGER, total INTEGER)",
        "INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)",
        "INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')",
        "INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)",
    };

    /** WHERE-ovi iz slučaja (2). */
    private static final String[] CASE2_WHERES = {
        "id = 1000", "1000 = id", "age = 30", "age >= 30", "age > 30", "age < 40", "age <= 30",
        "30 <= age", "age BETWEEN 20 AND 40", "age > 20 AND age < 40 AND age > 25",
        "age > 20 AND city_id = 10", "age = 30 AND id = 1000", "id > 2", "name = 'Ada'",
        "age = NULL", "id = NULL", "age IS NULL", "age <> 30", "NOT age = 30", "age = 30 OR id = 1",
    };

    private static final String[] SYNC_WHERES = {
        "id = 1", "id = 4", "id = 5", "id = 1000", "age = 22", "age = 23", "age = 30", "age >= 30",
        "age < 30", "age BETWEEN 20 AND 40", "age = NULL",
    };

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

    private static String select(String where) {
        return "SELECT * FROM users WHERE " + where;
    }

    private void createBoth() {
        assertEquals("OK", run("CREATE INDEX idx_users_id ON users(id) USING HASH").render());
        assertEquals("OK", run("CREATE INDEX idx_users_age ON users(age) USING BTREE").render());
    }

    private static List<String> chain(Operator op) {
        List<String> out = new ArrayList<>();
        Operator cur = op;
        while (true) {
            out.add(cur.label());
            List<Operator> ch = cur.children();
            if (ch.isEmpty()) {
                return out;
            }
            assertEquals(1, ch.size(), "chain expects a single child: " + cur.label());
            cur = ch.get(0);
        }
    }

    private List<String> chainOf(Planner p, String where) {
        return chain(p.plan(bound(select(where))));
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

    private List<String> rows(Planner p, String sql) {
        return multiset(drain(p.plan(bound(sql))));
    }

    private List<String> names(Planner p, String where) {
        List<String> out = new ArrayList<>();
        for (Object[] r : drain(p.plan(bound("SELECT name FROM users WHERE " + where)))) {
            out.add((String) r[0]);
        }
        return out;
    }

    private static List<String> sortedOf(String... xs) {
        List<String> l = new ArrayList<>(Arrays.asList(xs));
        Collections.sort(l);
        return l;
    }

    private static List<String> sorted(List<String> xs) {
        List<String> l = new ArrayList<>(xs);
        Collections.sort(l);
        return l;
    }

    private void assertSame3(String where) {
        String sql = select(where);
        List<String> viaPlanner = rows(planner, sql);
        assertEquals(rows(seqPlanner, sql), viaPlanner, where);
        assertEquals(multiset(run(sql).rows()), viaPlanner, where);
    }

    private static final List<String> SEQ = List.of("Project", "Filter", "SeqScan(users)");

    // ---- (1) CREATE INDEX kroz SQL -------------------------------------------------------

    @Test
    void case1CreateIndexThroughSql() {
        assertInstanceOf(BoundCreateIndex.class,
                analyzer.analyze(Parser.parse("CREATE INDEX idx_users_id ON users(id) USING HASH")));
        createBoth();
        assertEquals(List.of(ID_DEF, AGE_DEF), catalog.indexes("users"));
        assertEquals(4, store.index("idx_users_id").get().size());
        assertEquals(3, store.index("idx_users_age").get().size());

        List<IndexDef> before = catalog.indexes("users");
        AnalysisException noTable = assertThrows(AnalysisException.class,
                () -> run("CREATE INDEX i1 ON nope(id) USING HASH"));
        assertEquals("no such table: nope", noTable.getMessage());
        AnalysisException noCol = assertThrows(AnalysisException.class,
                () -> run("CREATE INDEX i2 ON users(nope) USING HASH"));
        assertEquals("no such column: nope", noCol.getMessage());
        AnalysisException dup = assertThrows(AnalysisException.class,
                () -> run("CREATE INDEX idx_users_id ON users(name) USING BTREE"));
        assertEquals("index already exists: idx_users_id", dup.getMessage());
        assertEquals(before, catalog.indexes("users"));
        assertFalse(catalog.indexExists("i1"));
        assertFalse(catalog.indexExists("i2"));
        assertTrue(store.index("i1").isEmpty());

        Engine engine = new Engine();
        for (String sql : FIXTURE) {
            engine.execute(sql);
        }
        assertEquals("OK", engine.execute("CREATE INDEX idx_users_id ON users(id) USING HASH").render());
        SqlException e = assertThrows(SqlException.class,
                () -> engine.execute("CREATE INDEX idx_users_id ON users(id) USING HASH"));
        assertEquals("index already exists: idx_users_id", e.getMessage());
        assertEquals(1, engine.execute("SELECT name FROM users WHERE id = 1000").rows().size());

        Executor plain = new Executor(catalog, new InMemoryStorage(catalog));
        IllegalStateException ise = assertThrows(IllegalStateException.class,
                () -> plain.execute(new BoundCreateIndex(new IndexDef("ix", "users", "name", IndexKind.HASH))));
        assertEquals("indexes require IndexedStorage", ise.getMessage());
        assertFalse(catalog.indexExists("ix"));
    }

    // ---- (2) odabir plana ----------------------------------------------------------------

    @Test
    void case2PlanSelection() {
        createBoth();
        assertEquals(List.of("Project", "IndexScan(users, idx_users_id, id = 1000)"), chainOf(planner, "id = 1000"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_id, id = 1000)"), chainOf(planner, "1000 = id"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age = 30)"), chainOf(planner, "age = 30"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age >= 30)"), chainOf(planner, "age >= 30"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age > 30)"), chainOf(planner, "age > 30"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age < 40)"), chainOf(planner, "age < 40"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age <= 30)"), chainOf(planner, "age <= 30"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age >= 30)"), chainOf(planner, "30 <= age"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_age, age >= 20 AND age <= 40)"),
                chainOf(planner, "age BETWEEN 20 AND 40"));
        assertEquals(List.of("Project", "Filter", "IndexScan(users, idx_users_age, age > 20 AND age < 40)"),
                chainOf(planner, "age > 20 AND age < 40 AND age > 25"));
        assertEquals(List.of("Project", "Filter", "IndexScan(users, idx_users_age, age > 20)"),
                chainOf(planner, "age > 20 AND city_id = 10"));
        assertEquals(List.of("Project", "Filter", "IndexScan(users, idx_users_id, id = 1000)"),
                chainOf(planner, "age = 30 AND id = 1000"));
        assertEquals(SEQ, chainOf(planner, "id > 2"));
        for (String w : new String[] {"name = 'Ada'", "age = NULL", "id = NULL", "age IS NULL", "age <> 30",
                "NOT age = 30", "age = 30 OR id = 1"}) {
            assertEquals(SEQ, chainOf(planner, w), w);
        }
        assertEquals(List.of("Project", "SeqScan(users)"), chain(planner.plan(bound("SELECT * FROM users"))));
        assertEquals(SEQ, chainOf(seqPlanner, "id = 1000"));

        Planner noIdx = new Planner(catalog, new InMemoryStorage(catalog));
        for (String w : CASE2_WHERES) {
            for (String label : chainOf(noIdx, w)) {
                assertFalse(label.startsWith("IndexScan"), w);
            }
        }

        IndexScan scan = (IndexScan) planner.plan(bound(select("age BETWEEN 20 AND 40"))).children().get(0);
        assertEquals(AGE_DEF, scan.def());
        assertEquals(IndexCondition.range(20L, true, 40L, true), scan.condition());
    }

    // ---- (3) rezultati jednaki seq-scanu --------------------------------------------------

    @Test
    void case3ResultsEqualSeqScan() {
        createBoth();
        List<String> wheres = new ArrayList<>(Arrays.asList(CASE2_WHERES));
        wheres.addAll(List.of("age >= 30 AND age <= 30", "age BETWEEN 40 AND 20", "age > 40", "id = 999"));
        for (String w : wheres) {
            assertEquals(rows(seqPlanner, select(w)), rows(planner, select(w)), w);
        }
        assertEquals(List.of("Zoe"), names(planner, "id = 1000"));
        assertEquals(sortedOf("Ada", "Cy", "Zoe"), sorted(names(planner, "age >= 30")));
        assertEquals(List.of("Ada", "Zoe"), names(planner, "age = 30")); // redom RID-ova
        assertEquals(sortedOf("Ada", "Cy", "Zoe"), sorted(names(planner, "age BETWEEN 20 AND 40")));
        assertEquals(List.of(), names(planner, "age = NULL"));
        assertEquals(List.of(), names(planner, "id = NULL"));
        assertEquals(List.of(), names(planner, "age BETWEEN 40 AND 20"));
        assertEquals(List.of(), names(planner, "id = 999"));
        assertEquals(List.of(), names(planner, "age > 40"));
        assertEquals(List.of("Ada", "Zoe"), names(planner, "age >= 30 AND age <= 30"));
    }

    // ---- (4) TEXT ključ ---------------------------------------------------------------------

    @Test
    void case4TextKey() {
        assertEquals("OK", run("CREATE INDEX idx_users_name ON users(name) USING BTREE").render());
        assertEquals(List.of("Project", "IndexScan(users, idx_users_name, name = 'Ada')"),
                chainOf(planner, "name = 'Ada'"));
        assertEquals(List.of("Project", "IndexScan(users, idx_users_name, name >= 'B')"),
                chainOf(planner, "name >= 'B'"));
        assertEquals(sortedOf("Ben", "Cy", "Zoe"), sorted(names(planner, "name >= 'B'")));
        assertEquals(List.of("Ada"), names(planner, "name = 'Ada'"));
        assertEquals("name = 'O''Brien'", IndexCondition.equalTo("O'Brien").describe("name"));
        assertEquals("c = TRUE", IndexCondition.equalTo(true).describe("c"));
        assertEquals("c = FALSE", IndexCondition.equalTo(false).describe("c"));
        assertEquals("age < 5", IndexCondition.range(null, false, 5L, false).describe("age"));
    }

    // ---- (5) sinkronizacija na razini SQL-a ----------------------------------------------

    private void checkSync() {
        for (String w : SYNC_WHERES) {
            assertSame3(w);
        }
        assertEquals(List.of("Project", "IndexScan(users, idx_users_id, id = 5)"), chainOf(planner, "id = 5"));
    }

    @Test
    void case5SyncAfterEveryStatement() {
        createBoth();
        checkSync();
        run("INSERT INTO users VALUES (4,'Dee',22,20)");
        checkSync();
        run("UPDATE users SET age = 23 WHERE id = 4");
        checkSync();
        run("UPDATE users SET id = 5 WHERE id = 4");
        checkSync();
        assertEquals(List.of("Dee"), names(planner, "id = 5"));
        run("DELETE FROM users WHERE id = 5");
        checkSync();
        assertEquals(List.of(), names(planner, "id = 5"));
        run("INSERT INTO users VALUES (5,'Eve',22,20)");
        checkSync();
        assertEquals(List.of("Eve"), names(planner, "id = 5"));
        run("UPDATE users SET age = NULL WHERE id = 1");
        checkSync();
        run("DELETE FROM users WHERE age >= 30");
        checkSync();
        assertThrows(AnalysisException.class, () -> run("UPDATE users SET age = 'x' WHERE id = 1"));
        checkSync();
        run("DELETE FROM users");
        checkSync();
        assertEquals(List.of(), names(planner, "id = 1000"));
    }

    // ---- (6) ALTER ADD COLUMN -------------------------------------------------------------

    @Test
    void case6AlterAddColumn() {
        createBoth();
        run("ALTER TABLE users ADD COLUMN c BOOLEAN");
        assertEquals(List.of("Project", "IndexScan(users, idx_users_id, id = 1000)"), chainOf(planner, "id = 1000"));
        List<Object[]> zoe = drain(planner.plan(bound(select("id = 1000"))));
        assertEquals(1, zoe.size());
        assertArrayEquals(new Object[] {1000L, "Zoe", 30L, null, null}, zoe.get(0));

        assertEquals("OK", run("CREATE INDEX idx_c ON users(c) USING HASH").render());
        run("UPDATE users SET c = TRUE WHERE id = 1");
        assertEquals(List.of("Project", "IndexScan(users, idx_c, c = TRUE)"), chainOf(planner, "c = TRUE"));
        assertEquals(List.of("Ada"), names(planner, "c = TRUE"));
        assertEquals(SEQ, chainOf(planner, "c = NULL"));
        assertEquals(List.of(), names(planner, "c = NULL"));
        assertSame3("c = TRUE");
    }

    // ---- (7) DROP pa CREATE ---------------------------------------------------------------

    @Test
    void case7DropThenCreate() {
        createBoth();
        run("DROP TABLE users");
        run("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        run("INSERT INTO users VALUES (1,'New',99,10)");
        assertEquals(SEQ, chainOf(planner, "id = 1"));
        assertEquals(List.of("New"), names(planner, "id = 1"));
        assertEquals("OK", run("CREATE INDEX idx_users_id ON users(id) USING HASH").render());
        assertEquals(List.of("Project", "IndexScan(users, idx_users_id, id = 1)"), chainOf(planner, "id = 1"));
        assertEquals(List.of("New"), names(planner, "id = 1"));
        assertSame3("id = 1");
    }

    // ---- (8) IndexScan i IndexCondition izravno ------------------------------------------

    @Test
    void case8IndexScanDirect() {
        createBoth();
        Index tree = store.index("idx_users_age").orElseThrow();
        IndexScan scan = new IndexScan(store, AGE_DEF, tree, 2, IndexCondition.range(30L, true, null, false));
        IllegalStateException notOpen = assertThrows(IllegalStateException.class, scan::next);
        assertTrue(notOpen.getMessage() != null);
        List<String> first = multiset(drain(scan));
        assertEquals(3, first.size());
        assertEquals(first, multiset(drain(scan)));
        assertThrows(IllegalStateException.class, scan::next); // nakon close()
        assertEquals("IndexScan(users, idx_users_age, age >= 30)", scan.label());
        assertTrue(scan.children().isEmpty());

        // obrisani red u ručno napunjenom indeksu
        run("DELETE FROM users WHERE id = 1");
        IndexDef staleDef = new IndexDef("idx_stale", "users", "id", IndexKind.HASH);
        HashIndex h = new HashIndex();
        h.insert(1L, new RID(0));
        IndexScan stale = new IndexScan(store, staleDef, h, 0, IndexCondition.equalTo(1L));
        stale.open();
        IllegalStateException e = assertThrows(IllegalStateException.class, stale::next);
        assertTrue(e.getMessage().contains("stale index entry"), e.getMessage());
        assertEquals("stale index entry: idx_stale -> users#0", e.getMessage());
        stale.close();

        // RID živog reda s vrijednošću izvan uvjeta
        HashIndex wrong = new HashIndex();
        wrong.insert(3L, new RID(1)); // slot 1 je Ben (id = 2)
        IndexScan mismatch = new IndexScan(store, staleDef, wrong, 0, IndexCondition.equalTo(3L));
        mismatch.open();
        IllegalStateException e2 = assertThrows(IllegalStateException.class, mismatch::next);
        assertTrue(e2.getMessage().contains("stale index entry"), e2.getMessage());
        mismatch.close();

        assertThrows(IllegalArgumentException.class, () -> IndexCondition.equalTo(null));
        assertThrows(IllegalArgumentException.class, () -> IndexCondition.range(null, true, null, true));
        assertThrows(IllegalArgumentException.class, () -> new IndexCondition(1L, 0L, true, null, false));
        UnsupportedOperationException uoe = assertThrows(UnsupportedOperationException.class,
                () -> IndexCondition.range(1L, true, 5L, true).probe(new HashIndex()));
        assertEquals("hash index has no range", uoe.getMessage());

        IndexCondition eq = IndexCondition.equalTo(30L);
        assertTrue(eq.isEquality());
        assertTrue(eq.matches(30L));
        assertFalse(eq.matches(31L));
        assertFalse(eq.matches(null));
        IndexCondition r = IndexCondition.range(20L, false, 40L, true);
        assertFalse(r.isEquality());
        assertFalse(r.matches(20L));
        assertTrue(r.matches(21L));
        assertTrue(r.matches(40L));
        assertFalse(r.matches(41L));
        assertFalse(r.matches(null));
        SortedIndex s = new SortedIndex();
        s.insert(5L, new RID(3));
        assertEquals(List.of(new RID(3)), IndexCondition.range(1L, true, 5L, true).probe(s));
        assertEquals(List.of(new RID(3)), IndexCondition.equalTo(5L).probe(s));
    }
}
