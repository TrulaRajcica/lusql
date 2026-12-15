package com.algebra.lusql.index;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.catalog.Bool3;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogException;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import com.algebra.lusql.storage.StorageException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IndexSyncTest {

    private static final IndexDef ID_DEF = new IndexDef("idx_users_id", "users", "id", IndexKind.HASH);
    private static final IndexDef AGE_DEF = new IndexDef("idx_users_age", "users", "age", IndexKind.BTREE);
    private static final String USERS_DDL =
            "CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)";

    private Catalog catalog;
    private StorageEngine base;
    private IndexedStorage store;
    private Analyzer analyzer;
    private Executor executor;

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    private void register(IndexDef def) {
        catalog.createIndex(def);
        store.createIndex(def);
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        base = new InMemoryStorage(catalog);
        store = new IndexedStorage(catalog, base);
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, store);
        run(USERS_DDL);
        run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),"
                + "(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
        register(ID_DEF);
        register(AGE_DEF);
    }

    // ---- pomoćne metode ----------------------------------------------------------------

    private Index hash() {
        return store.index("idx_users_id").orElseThrow();
    }

    private Index tree() {
        return store.index("idx_users_age").orElseThrow();
    }

    private int col(String table, String column) {
        return catalog.get(table).indexOf(column);
    }

    /** Seq-put: RID-ovi živih redova za koje predikat nad stupcem daje točno TRUE, po slotu. */
    private List<RID> seq(String table, String column, Function<Object, Bool3> pred) {
        int c = col(table, column);
        List<RID> out = new ArrayList<>();
        Iterator<Row> it = store.scan(table);
        while (it.hasNext()) {
            Row r = it.next();
            if (pred.apply(r.get(c)).isTrue()) {
                out.add(r.rid());
            }
        }
        out.sort(Comparator.comparingInt(RID::slot));
        return out;
    }

    private static List<RID> sorted(List<RID> rids) {
        List<RID> out = new ArrayList<>(rids);
        out.sort(Comparator.comparingInt(RID::slot));
        return out;
    }

    private void checkLookup(Index idx, String table, String column, Object key) {
        List<RID> viaIndex = idx.lookup(key);
        assertEquals(seq(table, column, v -> Values.eq(v, key)), viaIndex,
                "lookup " + column + " = " + key);
        int c = col(table, column);
        for (RID rid : viaIndex) {
            assertEquals(key, store.get(table, rid)[c]);
        }
    }

    private void checkRange(Index idx, String table, String column,
                            Object lo, boolean loInc, Object hi, boolean hiInc) {
        List<RID> viaIndex = idx.range(lo, loInc, hi, hiInc);
        List<RID> viaSeq = seq(table, column, v -> {
            Bool3 a = lo == null ? Bool3.TRUE : (loInc ? Values.ge(v, lo) : Values.gt(v, lo));
            Bool3 b = hi == null ? Bool3.TRUE : (hiInc ? Values.le(v, hi) : Values.lt(v, hi));
            if (v == null) {
                return Bool3.UNKNOWN;
            }
            return a.and(b);
        });
        assertEquals(viaSeq, sorted(viaIndex), "range " + column);
    }

    private void check() {
        Index h = hash();
        Index t = tree();
        for (Object k : new Object[] {1L, 2L, 3L, 4L, 5L, Long.valueOf(Long.parseLong("1000"))}) {
            checkLookup(h, "users", "id", k);
        }
        for (Object k : new Object[] {22L, 23L, 30L, 31L, 40L}) {
            checkLookup(t, "users", "age", k);
        }
        checkRange(t, "users", "age", 30L, true, null, false);
        checkRange(t, "users", "age", null, false, 30L, false);
        checkRange(t, "users", "age", 20L, true, 40L, true);
        checkRange(t, "users", "age", 31L, false, 40L, true);
        store.verify("users");
    }

    // ---- (1) backfill ------------------------------------------------------------------

    @Test
    void case1Backfill() {
        assertEquals(4, hash().size());
        assertEquals(3, tree().size());
        assertEquals(List.of(), hash().lookup(null));
        assertEquals(List.of(), tree().lookup(null));
        assertEquals(IndexKind.HASH, hash().kind());
        assertEquals(IndexKind.BTREE, tree().kind());
        check();
    }

    // ---- (2) sinkronizacija nakon svake naredbe -----------------------------------------

    @Test
    void case2SyncAfterEveryStatement() {
        run("INSERT INTO users VALUES (4,'Dee',22,20)");
        check();
        List<RID> dee = hash().lookup(4L);
        assertEquals(1, dee.size());
        RID deeRid = dee.get(0);

        run("UPDATE users SET age = 23 WHERE id = 4");
        check();
        assertEquals(List.of(deeRid), tree().lookup(23L));
        assertEquals(List.of(), tree().lookup(22L));

        run("UPDATE users SET id = 5 WHERE id = 4");
        check();
        assertEquals(List.of(), hash().lookup(4L));
        assertEquals(List.of(deeRid), hash().lookup(5L));

        run("DELETE FROM users WHERE id = 5");
        check();
        assertEquals(List.of(), hash().lookup(5L));
        StorageException gone = assertThrows(StorageException.class, () -> store.get("users", deeRid));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, gone.kind());

        run("INSERT INTO users VALUES (5,'Eve',22,20)");
        check();
        List<RID> eve = hash().lookup(5L);
        assertEquals(1, eve.size());
        assertNotEquals(deeRid, eve.get(0));

        int treeBefore = tree().size();
        run("UPDATE users SET age = NULL WHERE id = 1");
        check();
        assertFalse(tree().lookup(30L).contains(new RID(0)));
        assertEquals(treeBefore - 1, tree().size());

        run("UPDATE users SET age = 30 WHERE id = 2");
        check();
        assertTrue(tree().lookup(30L).contains(new RID(1)));

        int hashSize = hash().size();
        int treeSize = tree().size();
        run("UPDATE users SET name = 'X' WHERE id = 3");
        check();
        assertEquals(hashSize, hash().size());
        assertEquals(treeSize, tree().size());

        run("DELETE FROM users WHERE age >= 30");
        check();

        run("DELETE FROM users");
        check();
        assertEquals(0, hash().size());
        assertEquals(0, tree().size());
    }

    // ---- (3) neuspjele operacije ne diraju indekse --------------------------------------

    private List<Object> snapshot() {
        List<Object> s = new ArrayList<>();
        s.add(hash().size());
        s.add(tree().size());
        for (long k = 0; k <= 50; k++) {
            s.add(hash().lookup(k));
            s.add(tree().lookup(k));
        }
        s.add(hash().lookup(1000L));
        s.add(tree().range(null, false, null, false));
        return s;
    }

    @Test
    void case3FailedOperationsLeaveIndexesUntouched() {
        List<Object> before = snapshot();

        assertThrows(AnalysisException.class, () -> run("UPDATE users SET age = 'x' WHERE id = 1"));
        assertEquals(before, snapshot());

        assertThrows(AnalysisException.class,
                () -> run("INSERT INTO users VALUES (8,'H',1,1),(9,'I','bad',1)"));
        assertEquals(before, snapshot());

        StorageException e1 = assertThrows(StorageException.class,
                () -> store.insert("users", new Object[] {1L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e1.kind());
        assertEquals(before, snapshot());

        RID ada = hash().lookup(1L).get(0);
        StorageException e2 = assertThrows(StorageException.class,
                () -> store.update("users", ada, new Object[] {1L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e2.kind());
        assertEquals(before, snapshot());

        StorageException e3 = assertThrows(StorageException.class,
                () -> store.delete("users", new RID(99)));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, e3.kind());
        assertEquals(before, snapshot());

        check();
    }

    // ---- (4) randomizirano --------------------------------------------------------------

    private static Long randomValue(Random rnd) {
        if (rnd.nextInt(10) == 0) {
            return null;
        }
        return Long.valueOf(rnd.nextInt(21));
    }

    @Test
    void case4Randomized() {
        run("CREATE TABLE r(k INTEGER, v INTEGER)");
        register(new IndexDef("idx_r_k", "r", "k", IndexKind.HASH));
        register(new IndexDef("idx_r_v", "r", "v", IndexKind.BTREE));
        Index hk = store.index("idx_r_k").orElseThrow();
        Index tv = store.index("idx_r_v").orElseThrow();

        Random rnd = new Random(42);
        List<RID> live = new ArrayList<>();
        for (int op = 0; op < 2000; op++) {
            int kind = live.isEmpty() ? 0 : rnd.nextInt(3);
            switch (kind) {
                case 0 -> live.add(store.insert("r", new Object[] {randomValue(rnd), randomValue(rnd)}));
                case 1 -> {
                    RID victim = live.get(rnd.nextInt(live.size()));
                    store.delete("r", victim);
                    live.remove(victim); // lista živih RID-ova u testu, ne tablica
                }
                default -> {
                    RID target = live.get(rnd.nextInt(live.size()));
                    store.update("r", target, new Object[] {randomValue(rnd), randomValue(rnd)});
                }
            }
            for (long key = 0; key <= 20; key++) {
                Long k = key;
                assertEquals(seq("r", "k", v -> Values.eq(v, k)), hk.lookup(k), "op " + op + " k=" + k);
                assertEquals(seq("r", "v", v -> Values.eq(v, k)), tv.lookup(k), "op " + op + " v=" + k);
            }
            checkRange(tv, "r", "v", 5L, true, 12L, false);
            store.verify("r");
        }
    }

    // ---- (5) ALTER ADD COLUMN -----------------------------------------------------------

    @Test
    void case5AlterAddColumnKeepsIndexes() {
        run("ALTER TABLE users ADD COLUMN c BOOLEAN");
        check();

        run("INSERT INTO users VALUES (6,'F',50,10,TRUE)");
        check();
        assertEquals(List.of(new RID(4)), hash().lookup(6L));
        assertEquals(List.of(new RID(4)), tree().lookup(50L));

        IndexDef cDef = new IndexDef("idx_users_c", "users", "c", IndexKind.BTREE);
        register(cDef);
        Index c = store.index("idx_users_c").orElseThrow();
        assertEquals(1, c.size());
        assertEquals(List.of(new RID(4)), c.lookup(true));

        run("UPDATE users SET c = FALSE WHERE id = 1");
        assertTrue(c.lookup(false).contains(new RID(0)));
        assertEquals(2, c.size());
        check();
        store.verify("users");
    }

    // ---- (6) DROP pa CREATE -------------------------------------------------------------

    @Test
    void case6DropThenCreateDoesNotReuseIndexes() {
        run("DROP TABLE users");
        assertEquals(List.of(), catalog.indexes("users"));
        assertFalse(catalog.indexExists("idx_users_id"));
        assertFalse(catalog.indexExists("idx_users_age"));
        assertTrue(store.index("idx_users_id").isEmpty());
        assertTrue(store.index("idx_users_age").isEmpty());
        assertEquals(List.of(), store.indexDefs("users"));

        run(USERS_DDL);
        run("INSERT INTO users VALUES (7,'G',1,1)");
        Iterator<Row> it = store.scan("users");
        assertTrue(it.hasNext());
        Row g = it.next();
        assertEquals(new RID(0), g.rid()); // isti slot kao stara Ada
        assertFalse(it.hasNext());
        assertEquals(List.of(), store.indexDefs("users"));

        assertDoesNotThrow(() -> register(ID_DEF));
        assertEquals(List.of(), hash().lookup(1L));
        assertEquals(List.of(new RID(0)), hash().lookup(7L));
        assertEquals(1, hash().size());
        store.verify("users");
    }

    // ---- (7) Catalog API ----------------------------------------------------------------

    @Test
    void case7CatalogApi() {
        List<IndexDef> before = catalog.indexes("users");
        assertEquals(List.of(ID_DEF, AGE_DEF), before);
        assertThrows(UnsupportedOperationException.class, () -> before.add(ID_DEF));

        CatalogException noTable = assertThrows(CatalogException.class,
                () -> catalog.createIndex(new IndexDef("i1", "nope", "id", IndexKind.HASH)));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, noTable.kind());
        assertEquals("no such table: nope", noTable.getMessage());

        CatalogException noCol = assertThrows(CatalogException.class,
                () -> catalog.createIndex(new IndexDef("i2", "users", "zzz", IndexKind.HASH)));
        assertEquals(CatalogException.Kind.NO_SUCH_COLUMN, noCol.kind());
        assertEquals("no such column: zzz", noCol.getMessage());

        CatalogException exists = assertThrows(CatalogException.class,
                () -> catalog.createIndex(new IndexDef("idx_users_id", "users", "name", IndexKind.BTREE)));
        assertEquals(CatalogException.Kind.INDEX_EXISTS, exists.kind());
        assertEquals("index already exists: idx_users_id", exists.getMessage());

        assertEquals(before, catalog.indexes("users"));
        assertFalse(catalog.indexExists("i1"));
        assertFalse(catalog.indexExists("i2"));
        assertEquals(ID_DEF, catalog.index("idx_users_id"));
        assertTrue(catalog.indexExists("idx_users_id"));
        assertEquals(List.of(), catalog.indexes("unknown"));

        CatalogException noIdx = assertThrows(CatalogException.class, () -> catalog.index("nope"));
        assertEquals(CatalogException.Kind.NO_SUCH_INDEX, noIdx.kind());
        assertEquals("no such index: nope", noIdx.getMessage());

        // drop jedne tablice ne dira indekse druge
        run("CREATE TABLE t2(a INTEGER)");
        IndexDef t2Def = new IndexDef("idx_t2_a", "t2", "a", IndexKind.HASH);
        register(t2Def);
        run("DROP TABLE t2");
        assertEquals(before, catalog.indexes("users"));
        assertEquals(before, store.indexDefs("users"));
        assertFalse(catalog.indexExists("idx_t2_a"));

        run("CREATE TABLE t3(a INTEGER)");
        IndexDef t3Def = new IndexDef("idx_t3_a", "t3", "a", IndexKind.BTREE);
        register(t3Def);
        catalog.drop("users");
        assertEquals(List.of(t3Def), catalog.indexes("t3"));
        assertEquals(t3Def, catalog.index("idx_t3_a"));
        assertEquals(List.of(), catalog.indexes("users"));

        assertThrows(IllegalArgumentException.class,
                () -> new IndexDef(" ", "users", "id", IndexKind.HASH));
        assertThrows(IllegalArgumentException.class,
                () -> new IndexDef("x", "", "id", IndexKind.HASH));
        assertThrows(IllegalArgumentException.class,
                () -> new IndexDef("x", "users", " ", IndexKind.HASH));
        assertThrows(NullPointerException.class,
                () -> new IndexDef("x", "users", "id", null));
        assertThrows(NullPointerException.class,
                () -> new IndexDef(null, "users", "id", IndexKind.HASH));
        assertThrows(NullPointerException.class, () -> catalog.createIndex(null));
    }

    // ---- (8) IndexedStorage API ---------------------------------------------------------

    private static List<Row> drain(Iterator<Row> it) {
        List<Row> out = new ArrayList<>();
        while (it.hasNext()) {
            out.add(it.next());
        }
        return out;
    }

    @Test
    void case8IndexedStorageApi() {
        IllegalArgumentException dup = assertThrows(IllegalArgumentException.class,
                () -> store.createIndex(ID_DEF));
        assertEquals("index already exists: idx_users_id", dup.getMessage());

        List<IndexDef> defs = store.indexDefs("users");
        assertEquals(List.of(ID_DEF, AGE_DEF), defs);
        CatalogException noCol = assertThrows(CatalogException.class,
                () -> store.createIndex(new IndexDef("idx_bad", "users", "zzz", IndexKind.HASH)));
        assertEquals(CatalogException.Kind.NO_SUCH_COLUMN, noCol.kind());
        assertEquals(defs, store.indexDefs("users"));
        assertTrue(store.index("idx_bad").isEmpty());

        StorageException noTable = assertThrows(StorageException.class,
                () -> store.createIndex(new IndexDef("idx_nope", "nope", "id", IndexKind.HASH)));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, noTable.kind());
        assertTrue(store.index("idx_nope").isEmpty());
        assertTrue(store.index("never").isEmpty());

        assertEquals(new RID(4), store.insert("users", new Object[] {8L, "H", 22L, 1L}));
        assertEquals(new RID(5), store.insert("users", new Object[] {9L, "I", null, null}));
        assertEquals(List.of(new RID(4)), hash().lookup(8L));
        assertEquals(List.of(new RID(5)), hash().lookup(9L));

        assertEquals(drain(base.scan("users")), drain(store.scan("users")));
        for (Row r : drain(base.scan("users"))) {
            assertArrayEquals(base.get("users", r.rid()), store.get("users", r.rid()));
        }
        check();
    }
}
