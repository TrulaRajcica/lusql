package com.algebra.lusql.index;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundCreateIndex;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogException;
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * S-802: redoslijed operacija. Neuspjela mutacija ili neuspjeli CREATE INDEX ne smije ostaviti
 * Catalog, CatalogSink, pohranu i indekse u neskladu.
 */
class IndexOrderingTest {

    private static final IndexDef IDX_A = new IndexDef("idx_a", "t", "a", IndexKind.HASH);
    private static final IndexDef IDX_B = new IndexDef("idx_b", "t", "b", IndexKind.BTREE);

    private static List<Row> drain(Iterator<Row> it) {
        List<Row> out = new ArrayList<>();
        while (it.hasNext()) {
            out.add(it.next());
        }
        return out;
    }

    private static final class CountingSink implements CatalogSink {
        int saves = 0;

        @Override
        public void save(Catalog catalog) {
            saves++;
        }
    }

    private static Catalog catalogWith(String ddl) {
        Catalog catalog = new Catalog();
        Executor ex = new Executor(catalog, new InMemoryStorage(catalog));
        // samo za stvaranje sheme; pohrana iz ovog executora se ne koristi
        ex.execute(new Analyzer(catalog).analyze(Parser.parse(ddl)));
        return catalog;
    }

    // ---- (1) insert/update provjeravaju ključeve prije zapisa -------------------------

    private IndexedStorage twoIndexStore(Catalog catalog) {
        IndexedStorage store = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        store.createTable("t");
        catalog.createIndex(IDX_A);
        store.createIndex(IDX_A);
        catalog.createIndex(IDX_B);
        store.createIndex(IDX_B);
        return store;
    }

    @Test
    void case1InsertWithBadKeyChangesNothing() {
        Catalog catalog = catalogWith("CREATE TABLE t (a INTEGER, b INTEGER)");
        IndexedStorage store = twoIndexStore(catalog);
        Index a = store.index("idx_a").orElseThrow();
        Index b = store.index("idx_b").orElseThrow();

        RID ok = store.insert("t", new Object[] {1L, 2L});
        assertEquals(new RID(0), ok);

        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> store.insert("t", new Object[] {5L, 1.5d}));
        assertEquals("unsupported index key type: Double", e1.getMessage());
        assertEquals(1, drain(store.scan("t")).size());
        assertEquals(List.of(), a.lookup(5L));
        assertEquals(1, a.size());
        assertEquals(1, b.size());
        store.verify("t");

        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> store.insert("t", new Object[] {1.5d, 5L}));
        assertEquals("unsupported index key type: Double", e2.getMessage());
        assertEquals(1, drain(store.scan("t")).size());
        assertEquals(List.of(), b.lookup(5L));
        assertEquals(1, a.size());
        assertEquals(1, b.size());
        store.verify("t");

        StorageException arity = assertThrows(StorageException.class,
                () -> store.insert("t", new Object[] {1L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, arity.kind());
        assertEquals(1, drain(store.scan("t")).size());
        store.verify("t");

        // sljedeći uspješni insert dobiva sljedeći slot: neuspjesi nisu potrošili slot
        assertEquals(new RID(1), store.insert("t", new Object[] {3L, 4L}));
        store.verify("t");
    }

    @Test
    void case1UpdateWithBadKeyChangesNothing() {
        Catalog catalog = catalogWith("CREATE TABLE t (a INTEGER, b INTEGER)");
        IndexedStorage store = twoIndexStore(catalog);
        Index a = store.index("idx_a").orElseThrow();
        Index b = store.index("idx_b").orElseThrow();
        RID rid = store.insert("t", new Object[] {1L, 2L});

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> store.update("t", rid, new Object[] {7L, 2.5d}));
        assertEquals("unsupported index key type: Double", e.getMessage());
        assertArrayEquals(new Object[] {1L, 2L}, store.get("t", rid));
        assertEquals(List.of(rid), a.lookup(1L));
        assertEquals(List.of(), a.lookup(7L));
        assertEquals(List.of(rid), b.lookup(2L));
        store.verify("t");

        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> store.update("t", rid, new Object[] {2.5d, 7L}));
        assertEquals("unsupported index key type: Double", e2.getMessage());
        assertArrayEquals(new Object[] {1L, 2L}, store.get("t", rid));
        store.verify("t");

        StorageException arity = assertThrows(StorageException.class,
                () -> store.update("t", rid, new Object[] {1L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, arity.kind());
        store.verify("t");
    }

    // ---- (2) neuspjeli backfill ne mijenja Catalog ni sink ----------------------------

    @Test
    void case2FailedBackfillLeavesCatalogAndSinkUntouched() {
        Catalog catalog = new Catalog();
        IndexedStorage indexed = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        CountingSink sink = new CountingSink();
        Executor executor = new Executor(catalog, indexed, sink);
        Analyzer analyzer = new Analyzer(catalog);

        executor.execute(analyzer.analyze(Parser.parse("CREATE TABLE t (a INTEGER)")));
        RID bad = indexed.insert("t", new Object[] {1.5d}); // mimo analyzera, bez indeksa
        int savesBefore = sink.saves;

        String sql = "CREATE INDEX i ON t(a) USING BTREE";
        assertThrows(IllegalArgumentException.class,
                () -> executor.execute(analyzer.analyze(Parser.parse(sql))));
        assertFalse(catalog.indexExists("i"));
        assertEquals(savesBefore, sink.saves);
        assertTrue(indexed.index("i").isEmpty());

        indexed.delete("t", bad);
        indexed.insert("t", new Object[] {2L});
        Result r = executor.execute(analyzer.analyze(Parser.parse(sql)));
        assertEquals(Result.Kind.OK, r.kind());
        assertTrue(catalog.indexExists("i"));
        assertEquals(1, indexed.index("i").orElseThrow().size());
        assertEquals(savesBefore + 1, sink.saves);
        indexed.verify("t");
    }

    // ---- (3) definicija već u Catalogu: indeks se ne registrira, sink se ne zove -------

    @Test
    void case3CatalogConflictDoesNotRegisterIndex() {
        Catalog catalog = new Catalog();
        IndexedStorage indexed = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        CountingSink sink = new CountingSink();
        Executor executor = new Executor(catalog, indexed, sink);
        executor.execute(new Analyzer(catalog).analyze(Parser.parse("CREATE TABLE t (a INTEGER)")));
        indexed.insert("t", new Object[] {1L});
        int savesBefore = sink.saves;

        IndexDef def = new IndexDef("i", "t", "a", IndexKind.HASH);
        catalog.createIndex(def);

        CatalogException e = assertThrows(CatalogException.class,
                () -> executor.execute(new BoundCreateIndex(def)));
        assertEquals(CatalogException.Kind.INDEX_EXISTS, e.kind());
        assertEquals("index already exists: i", e.getMessage());
        assertTrue(indexed.index("i").isEmpty());
        assertEquals(savesBefore, sink.saves);
    }

    // ---- (4) PreparedIndex ------------------------------------------------------------

    @Test
    void case4PreparedIndex() {
        Catalog catalog = catalogWith("CREATE TABLE t (a INTEGER, b INTEGER)");
        IndexedStorage store = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        store.createTable("t");
        store.insert("t", new Object[] {1L, 2L});
        store.insert("t", new Object[] {3L, null});

        IndexedStorage.PreparedIndex pa = store.prepareIndex(IDX_A);
        assertEquals(IDX_A, pa.def());
        assertTrue(store.index("idx_a").isEmpty()); // prepare bez commita ne registrira
        assertEquals(List.of(), store.indexDefs("t"));

        pa.commit();
        Index a = store.index("idx_a").orElseThrow();
        assertEquals(2, a.size());
        store.verify("t");

        IllegalStateException twice = assertThrows(IllegalStateException.class, pa::commit);
        assertEquals("index already committed: idx_a", twice.getMessage());
        assertEquals(a, store.index("idx_a").orElseThrow());

        IllegalArgumentException dup = assertThrows(IllegalArgumentException.class,
                () -> store.prepareIndex(IDX_A));
        assertEquals("index already exists: idx_a", dup.getMessage());

        // ime registrirano između prepare i commit: commit baca i ništa ne mijenja
        IndexDef other = new IndexDef("idx_x", "t", "b", IndexKind.BTREE);
        IndexedStorage.PreparedIndex p1 = store.prepareIndex(other);
        IndexedStorage.PreparedIndex p2 = store.prepareIndex(other);
        p1.commit();
        Index registered = store.index("idx_x").orElseThrow();
        IllegalArgumentException race = assertThrows(IllegalArgumentException.class, p2::commit);
        assertEquals("index already exists: idx_x", race.getMessage());
        assertEquals(registered, store.index("idx_x").orElseThrow());
        assertEquals(1, registered.size());

        // createIndex = prepareIndex(def).commit(), iste poruke
        IllegalArgumentException viaCreate = assertThrows(IllegalArgumentException.class,
                () -> store.createIndex(IDX_A));
        assertEquals("index already exists: idx_a", viaCreate.getMessage());
        StorageException noTable = assertThrows(StorageException.class,
                () -> store.prepareIndex(new IndexDef("idx_n", "nope", "a", IndexKind.HASH)));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, noTable.kind());
        CatalogException noCol = assertThrows(CatalogException.class,
                () -> store.prepareIndex(new IndexDef("idx_c", "t", "zzz", IndexKind.HASH)));
        assertEquals(CatalogException.Kind.NO_SUCH_COLUMN, noCol.kind());
        assertTrue(store.index("idx_n").isEmpty());
        assertTrue(store.index("idx_c").isEmpty());
        store.verify("t");
    }
}
