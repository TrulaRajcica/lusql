package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import com.algebra.lusql.storage.StorageException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class PersistentStorageTest {

    private static final Object[] A = {1L, "a"};
    private static final Object[] B = {2L, "b"};
    private static final Object[] C = {3L, "c"};
    private static final Object[] D = {4L, "d"};

    @TempDir
    Path dir;

    private Catalog catalog;
    private BufferPool pool;
    private PersistentStorage persistent;
    /** Sve operacije kroz sučelje. */
    private StorageEngine store;
    private final List<PersistentStorage> opened = new ArrayList<>();

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        pool = new BufferPool(8);
        persistent = open(dir, catalog, pool);
        store = persistent;
        catalog.create(tSchema("t"));
        store.createTable("t");
    }

    @AfterEach
    void tearDown() {
        for (PersistentStorage s : opened) {
            s.close();
        }
    }

    // ---------------------------------------------------------------- pomoćno

    private static TableSchema tSchema(String name) {
        return new TableSchema(name, List.of(
                new Column("a", Type.INTEGER, true),
                new Column("b", Type.TEXT, true)));
    }

    private PersistentStorage open(Path d, Catalog c, BufferPool p) {
        PersistentStorage s = new PersistentStorage(d, c, p);
        opened.add(s);
        return s;
    }

    /** close pa ponovno otvaranje nad istim catalogom s novim poolom. */
    private void reopen(int capacity) {
        persistent.close();
        pool = new BufferPool(capacity);
        persistent = open(dir, catalog, pool);
        store = persistent;
    }

    private static List<Row> scanAll(StorageEngine s, String table) {
        List<Row> out = new ArrayList<>();
        for (Iterator<Row> it = s.scan(table); it.hasNext(); ) {
            out.add(it.next());
        }
        return out;
    }

    private List<Row> scanAll() {
        return scanAll(store, "t");
    }

    private static Row row(int slot, Object... values) {
        return new Row(new RID(slot), values);
    }

    private static void assertSameRows(List<Row> expected, List<Row> actual) {
        assertEquals(expected.size(), actual.size(), "row count");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).rid(), actual.get(i).rid(), "rid at " + i);
            assertArrayEquals(expected.get(i).values(), actual.get(i).values(),
                    "values at " + expected.get(i).rid());
        }
    }

    private static StorageException storageError(StorageException.Kind kind, Executable e) {
        StorageException ex = assertThrows(StorageException.class, e);
        assertEquals(kind, ex.kind());
        return ex;
    }

    private static void assertNoPins(BufferPool p) {
        for (PageKey k : p.residentKeys()) {
            assertEquals(0, p.pinCount(k.file(), k.pageId()), "pinned after call: " + k);
        }
    }

    private static String text(int n) {
        return "x".repeat(n);
    }

    // ---------------------------------------------------------------- (1) ugovor S-202..S-204

    @Test
    void insertAssignsConsecutiveSlotsAndGetReturnsValues() {
        RID r0 = store.insert("t", A);
        RID r1 = store.insert("t", B);
        RID r2 = store.insert("t", C);
        assertEquals(new RID(0), r0);
        assertEquals(new RID(1), r1);
        assertEquals(new RID(2), r2);
        assertArrayEquals(A, store.get("t", r0));
        assertArrayEquals(B, store.get("t", r1));
        assertArrayEquals(C, store.get("t", r2));
        assertNoPins(pool);
    }

    @Test
    void getReturnsCopy() {
        RID r0 = store.insert("t", A);
        Object[] got = store.get("t", r0);
        got[1] = "changed";
        assertArrayEquals(A, store.get("t", r0));
    }

    @Test
    void deleteIsTombstoneAndUpdateKeepsRid() {
        RID r0 = store.insert("t", A);
        RID r1 = store.insert("t", B);
        RID r2 = store.insert("t", C);
        store.delete("t", r1);
        assertArrayEquals(A, store.get("t", r0));
        assertArrayEquals(C, store.get("t", r2));
        StorageException ex = storageError(StorageException.Kind.NO_SUCH_ROW,
                () -> store.get("t", r1));
        assertEquals("no such row: t#1", ex.getMessage());
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.delete("t", r1));
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.update("t", r1, D));
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.get("t", new RID(99)));
        assertSameRows(List.of(row(0, A), row(2, C)), scanAll());

        RID r3 = store.insert("t", D);
        assertEquals(new RID(3), r3);

        Object[] c2 = {33L, "c-updated"};
        store.update("t", r2, c2);
        assertArrayEquals(c2, store.get("t", r2));
        assertSameRows(List.of(row(0, A), row(2, c2), row(3, D)), scanAll());
        assertNoPins(pool);
    }

    @Test
    void arityMismatchChangesNothing() {
        store.insert("t", A);
        List<Row> before = scanAll();
        int pages = persistent.pageCount("t");
        StorageException ex = storageError(StorageException.Kind.ARITY_MISMATCH,
                () -> store.insert("t", new Object[] {1L, "x", 2L}));
        assertEquals("arity mismatch: t expects 2 values, got 3", ex.getMessage());
        storageError(StorageException.Kind.ARITY_MISMATCH,
                () -> store.update("t", new RID(0), new Object[] {1L}));
        assertSameRows(before, scanAll());
        assertEquals(pages, persistent.pageCount("t"));
    }

    @Test
    void wrongTypeIsRejectedBeforeWrite() {
        store.insert("t", A);
        List<Row> before = scanAll();
        int pages = persistent.pageCount("t");
        assertThrows(IllegalArgumentException.class,
                () -> store.insert("t", new Object[] {"not a number", "x"}));
        assertSameRows(before, scanAll());
        assertEquals(pages, persistent.pageCount("t"));
    }

    @Test
    void nullArgumentsThrowNpe() {
        RID r0 = store.insert("t", A);
        assertThrows(NullPointerException.class, () -> store.insert("t", null));
        assertThrows(NullPointerException.class, () -> store.get("t", null));
        assertThrows(NullPointerException.class, () -> store.delete("t", null));
        assertThrows(NullPointerException.class, () -> store.update("t", null, A));
        assertThrows(NullPointerException.class, () -> store.update("t", r0, null));
        assertSameRows(List.of(row(0, A)), scanAll());
    }

    @Test
    void unknownTableIsNoSuchTable() {
        for (Executable e : List.<Executable>of(
                () -> store.insert("nope", A),
                () -> store.get("nope", new RID(0)),
                () -> store.delete("nope", new RID(0)),
                () -> store.update("nope", new RID(0), A),
                () -> store.scan("nope"),
                () -> store.dropTable("nope"),
                () -> store.createTable("nope"),
                () -> persistent.pageCount("nope"))) {
            StorageException ex = storageError(StorageException.Kind.NO_SUCH_TABLE, e);
            assertEquals("no such table: nope", ex.getMessage());
        }
    }

    @Test
    void tableDroppedFromCatalogIsNoSuchTable() {
        store.insert("t", A);
        catalog.drop("t");
        storageError(StorageException.Kind.NO_SUCH_TABLE, () -> store.insert("t", A));
        storageError(StorageException.Kind.NO_SUCH_TABLE, () -> store.scan("t"));
    }

    @Test
    void doubleCreateIsTableExists() {
        StorageException ex = storageError(StorageException.Kind.TABLE_EXISTS,
                () -> store.createTable("t"));
        assertEquals("table already exists: t", ex.getMessage());
    }

    @Test
    void deleteOfUnvisitedRowDuringScanIsSkipped() {
        store.insert("t", A);
        RID r1 = store.insert("t", B);
        store.insert("t", C);
        Iterator<Row> it = store.scan("t");
        assertEquals(row(0, A), it.next());
        assertDoesNotThrow(() -> store.delete("t", r1));
        assertTrue(it.hasNext());
        assertEquals(row(2, C), it.next());
        assertFalse(it.hasNext());
        assertThrows(NoSuchElementException.class, it::next);
    }

    @Test
    void updateDuringScanIsVisible() {
        store.insert("t", A);
        RID r1 = store.insert("t", B);
        Iterator<Row> it = store.scan("t");
        assertTrue(it.hasNext());
        Object[] b2 = {22L, "b".repeat(500)};
        store.update("t", r1, b2);
        assertEquals(row(0, A), it.next());
        Row second = it.next();
        assertEquals(new RID(1), second.rid());
        assertArrayEquals(b2, second.values());
        assertFalse(it.hasNext());
    }

    @Test
    void rowInsertedDuringScanIsNotVisited() {
        store.insert("t", A);
        store.insert("t", B);
        Iterator<Row> it = store.scan("t");
        assertEquals(row(0, A), it.next());
        assertEquals(new RID(2), store.insert("t", C));
        assertEquals(row(1, B), it.next());
        assertFalse(it.hasNext());
        assertThrows(NoSuchElementException.class, it::next);
    }

    @Test
    void scanRemoveIsNotSupported() {
        store.insert("t", A);
        Iterator<Row> it = store.scan("t");
        it.next();
        assertThrows(UnsupportedOperationException.class, it::remove);
    }

    @Test
    void manyRowsSpanSeveralDirectoryAndHeapPages() {
        int n = PersistentStorage.ENTRIES_PER_DIR_PAGE * 2 + 5;
        for (int i = 0; i < n; i++) {
            assertEquals(new RID(i), store.insert("t", new Object[] {(long) i, "r" + i}));
        }
        assertTrue(persistent.pageCount("t") > 3);
        List<Row> rows = scanAll();
        assertEquals(n, rows.size());
        for (int i = 0; i < n; i++) {
            assertEquals(row(i, (long) i, "r" + i), rows.get(i));
        }
        assertTrue(pool.maxResidentCount() <= 8);
    }

    // ---------------------------------------------------------------- (2) ALTER

    @Test
    void alterAddColumnPadsOldRowsWithNull() {
        RID r0 = store.insert("t", A);
        RID r1 = store.insert("t", B);
        catalog.addColumn("t", new Column("c", Type.BOOLEAN, true));
        assertArrayEquals(new Object[] {1L, "a", null}, store.get("t", r0));
        assertSameRows(List.of(row(0, 1L, "a", null), row(1, 2L, "b", null)), scanAll());
        RID r2 = store.insert("t", new Object[] {3L, "c", true});
        assertEquals(new RID(2), r2);
        assertArrayEquals(new Object[] {3L, "c", true}, store.get("t", r2));
        storageError(StorageException.Kind.ARITY_MISMATCH, () -> store.insert("t", A));
        store.update("t", r1, new Object[] {2L, "b", false});
        assertArrayEquals(new Object[] {2L, "b", false}, store.get("t", r1));
    }

    // ---------------------------------------------------------------- (3) reopen

    @Test
    void reopenRestoresRidsTombstonesUpdatesAndPadding() {
        store.insert("t", A);
        RID r1 = store.insert("t", B);
        RID r2 = store.insert("t", C);
        store.insert("t", D);
        store.delete("t", r1);
        store.update("t", r2, new Object[] {30L, null});
        catalog.addColumn("t", new Column("c", Type.BOOLEAN, true));
        store.insert("t", new Object[] {5L, "e", true});
        List<Row> before = scanAll();
        assertSameRows(List.of(
                row(0, 1L, "a", null),
                row(2, 30L, null, null),
                row(3, 4L, "d", null),
                row(4, 5L, "e", true)), before);

        reopen(8);
        assertSameRows(before, scanAll());
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.get("t", r1));
        assertEquals(new RID(5), store.insert("t", new Object[] {6L, "f", false}));

        reopen(8);
        assertArrayEquals(new Object[] {6L, "f", false}, store.get("t", new RID(5)));
        assertEquals(new RID(6), store.insert("t", new Object[] {7L, "g", null}));
    }

    @Test
    void reopenOfEmptyTable() {
        reopen(8);
        assertTrue(scanAll().isEmpty());
        assertEquals(new RID(0), store.insert("t", A));
    }

    @Test
    void reopenReadsOnlyHeaderPages() {
        for (int i = 0; i < 2000; i++) {
            store.insert("t", new Object[] {(long) i, "row-" + i});
        }
        reopen(8);
        assertEquals(1, pool.misses());
        assertEquals(1, pool.residentCount());
    }

    // ---------------------------------------------------------------- (4) duljina reda

    @Test
    void updateThatGrowsRowSurvivesReopen() {
        RID r0 = store.insert("t", new Object[] {1L, text(10)});
        RID r1 = store.insert("t", B);
        Object[] longer = {1L, text(2000)};
        store.update("t", r0, longer);
        assertEquals(r0, new RID(0));
        assertArrayEquals(longer, store.get("t", r0));
        reopen(8);
        assertArrayEquals(longer, store.get("t", r0));
        assertArrayEquals(B, store.get("t", r1));
        assertSameRows(List.of(new Row(r0, longer), new Row(r1, B)), scanAll());
    }

    @Test
    void rowLargerThanPageIsRejectedBeforeWrite() {
        RID r0 = store.insert("t", A);
        List<Row> before = scanAll();
        int pages = persistent.pageCount("t");
        IllegalArgumentException ins = assertThrows(IllegalArgumentException.class,
                () -> store.insert("t", new Object[] {1L, text(5000)}));
        assertTrue(ins.getMessage().startsWith("row too large: t"), ins.getMessage());
        assertEquals("row too large: t needs 5020 bytes, page holds 4092", ins.getMessage());
        IllegalArgumentException upd = assertThrows(IllegalArgumentException.class,
                () -> store.update("t", r0, new Object[] {1L, text(5000)}));
        assertTrue(upd.getMessage().startsWith("row too large: t"), upd.getMessage());
        assertSameRows(before, scanAll());
        assertEquals(pages, persistent.pageCount("t"));
        assertEquals(new RID(1), store.insert("t", B));
    }

    @Test
    void rowThatExactlyFillsPageFits() {
        // short n (2) + INTEGER (1 + 8) + TEXT (1 + 4 + len) = 16 + len; zapis = 4 + 16 + len
        int len = PageFile.PAGE_SIZE - 4 - 4 - 16;
        Object[] big = {1L, text(len)};
        RID r0 = store.insert("t", big);
        assertThrows(IllegalArgumentException.class,
                () -> store.insert("t", new Object[] {1L, text(len + 1)}));
        RID r1 = store.insert("t", A);
        reopen(8);
        assertArrayEquals(big, store.get("t", r0));
        assertArrayEquals(A, store.get("t", r1));
    }

    // ---------------------------------------------------------------- (5) DROP, CREATE, siročad

    @Test
    void dropDeletesFilesAndCreateStartsEmpty() {
        store.insert("t", A);
        store.insert("t", B);
        String stem = PersistentStorage.fileStem("t");
        assertTrue(Files.exists(dir.resolve(stem + ".dir")));
        assertTrue(Files.exists(dir.resolve(stem + ".heap")));

        catalog.drop("t");
        store.dropTable("t");
        assertFalse(Files.exists(dir.resolve(stem + ".dir")));
        assertFalse(Files.exists(dir.resolve(stem + ".heap")));
        storageError(StorageException.Kind.NO_SUCH_TABLE, () -> store.dropTable("t"));

        catalog.create(tSchema("t"));
        store.createTable("t");
        assertTrue(scanAll().isEmpty());
        assertEquals(new RID(0), store.insert("t", C));
        reopen(8);
        assertSameRows(List.of(row(0, C)), scanAll());
    }

    @Test
    void orphanFilesAreDeletedOnOpen() throws Exception {
        store.insert("t", A);
        persistent.close();
        String t = PersistentStorage.fileStem("t");
        String x = PersistentStorage.fileStem("x");
        Files.copy(dir.resolve(t + ".dir"), dir.resolve(x + ".dir"));
        Files.copy(dir.resolve(t + ".heap"), dir.resolve(x + ".heap"));
        Files.writeString(dir.resolve("notes.txt"), "keep");

        persistent = open(dir, catalog, new BufferPool(8));
        store = persistent;
        assertFalse(Files.exists(dir.resolve(x + ".dir")));
        assertFalse(Files.exists(dir.resolve(x + ".heap")));
        assertTrue(Files.exists(dir.resolve(t + ".dir")));
        assertTrue(Files.exists(dir.resolve("notes.txt")));
        assertSameRows(List.of(row(0, A)), scanAll());
    }

    @Test
    void catalogTableWithoutFilesIsEmpty() {
        persistent.close();
        catalog.create(tSchema("u"));
        persistent = open(dir, catalog, new BufferPool(8));
        store = persistent;
        assertTrue(scanAll(store, "u").isEmpty());
        assertEquals(new RID(0), store.insert("u", A));
        storageError(StorageException.Kind.TABLE_EXISTS, () -> store.createTable("u"));
    }

    @Test
    void emptyDirFileFromInterruptedCreateIsEmptyTable() throws Exception {
        persistent.close();
        catalog.create(tSchema("u"));
        String u = PersistentStorage.fileStem("u");
        Files.write(dir.resolve(u + ".dir"), new byte[0]);
        persistent = open(dir, catalog, new BufferPool(8));
        store = persistent;
        assertTrue(scanAll(store, "u").isEmpty());
        assertEquals(new RID(0), store.insert("u", A));
    }

    @Test
    void corruptHeaderIsRejected() throws Exception {
        persistent.close();
        Path dp = dir.resolve(PersistentStorage.fileStem("t") + ".dir");
        Files.write(dp, new byte[PageFile.PAGE_SIZE]);
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> new PersistentStorage(dir, catalog, new BufferPool(8)));
        assertEquals("corrupt table file: " + dp, ex.getMessage());
    }

    @Test
    void createTableOverStaleFileDoesNotResurrectRows() throws Exception {
        // stara tablica "t" u drugom direktoriju
        Path old = dir.resolve("old");
        Catalog oldCatalog = new Catalog();
        oldCatalog.create(tSchema("t"));
        PersistentStorage oldStore = open(old, oldCatalog, new BufferPool(8));
        oldStore.insert("t", A);
        oldStore.insert("t", B);
        oldStore.close();

        Path fresh = dir.resolve("fresh");
        Catalog c = new Catalog();
        PersistentStorage s = open(fresh, c, new BufferPool(8));
        String stem = PersistentStorage.fileStem("t");
        Files.copy(old.resolve(stem + ".dir"), fresh.resolve(stem + ".dir"));
        Files.copy(old.resolve(stem + ".heap"), fresh.resolve(stem + ".heap"));
        c.create(tSchema("t"));
        s.createTable("t");
        assertTrue(scanAll(s, "t").isEmpty());
        assertEquals(new RID(0), s.insert("t", C));
        s.close();

        PersistentStorage again = open(fresh, c, new BufferPool(8));
        assertSameRows(List.of(row(0, C)), scanAll(again, "t"));
    }

    // ---------------------------------------------------------------- (6) case-sensitive imena

    @Test
    void tablesDifferingOnlyInCaseAreIndependent() {
        assertNotEquals(PersistentStorage.fileStem("T"), PersistentStorage.fileStem("t"));
        assertEquals("t_74", PersistentStorage.fileStem("t"));
        catalog.create(tSchema("T"));
        store.createTable("T");
        store.insert("t", A);
        store.insert("T", B);
        store.insert("T", C);
        assertSameRows(List.of(row(0, A)), scanAll(store, "t"));
        assertSameRows(List.of(row(0, B), row(1, C)), scanAll(store, "T"));
        reopen(8);
        assertSameRows(List.of(row(0, A)), scanAll(store, "t"));
        assertSameRows(List.of(row(0, B), row(1, C)), scanAll(store, "T"));
        catalog.drop("T");
        store.dropTable("T");
        assertSameRows(List.of(row(0, A)), scanAll(store, "t"));
    }

    // ---------------------------------------------------------------- (7) prekinut insert

    @Test
    void interruptedInsertIsInvisibleAndSlotIsReused() {
        store.insert("t", A);
        store.insert("t", B);
        persistent.close();

        // ručno: heap zapis + unos direktorija za slot 2, bez povećanja slotCount
        String stem = PersistentStorage.fileStem("t");
        byte[] ghost = RowCodec.encode(catalog.get("t"), new Object[] {666L, "ghost"});
        try (PageFile heap = PageFile.open(dir.resolve(stem + ".heap"));
             PageFile dirFile = PageFile.open(dir.resolve(stem + ".dir"))) {
            int last = heap.pageCount() - 1;
            byte[] buf = new byte[PageFile.PAGE_SIZE];
            heap.read(last, buf);
            Page hp = new Page(heap, last, buf);
            int free = hp.getInt(0) == 0 ? 4 : hp.getInt(0);
            hp.putInt(free, ghost.length);
            hp.put(free + 4, ghost);
            hp.putInt(0, free + 4 + ghost.length);
            heap.write(last, buf);

            byte[] dbuf = new byte[PageFile.PAGE_SIZE];
            dirFile.read(1, dbuf);
            Page dp = new Page(dirFile, 1, dbuf);
            dp.putLong(2 * 8, ((long) last << 32) | free);
            dirFile.write(1, dbuf);

            byte[] header = new byte[PageFile.PAGE_SIZE];
            dirFile.read(0, header);
            assertEquals(2, new Page(dirFile, 0, header).getInt(8));
        }

        pool = new BufferPool(8);
        persistent = open(dir, catalog, pool);
        store = persistent;
        assertSameRows(List.of(row(0, A), row(1, B)), scanAll());
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.get("t", new RID(2)));
        storageError(StorageException.Kind.NO_SUCH_ROW, () -> store.delete("t", new RID(2)));

        assertEquals(new RID(2), store.insert("t", C));
        assertArrayEquals(C, store.get("t", new RID(2)));
        reopen(8);
        assertSameRows(List.of(row(0, A), row(1, B), row(2, C)), scanAll());
    }

    // ---------------------------------------------------------------- (8) close i kapacitet 1

    @Test
    void operationsAfterCloseThrow() {
        RID r0 = store.insert("t", A);
        Iterator<Row> it = store.scan("t");
        persistent.close();
        assertDoesNotThrow(persistent::close);
        for (Executable e : List.<Executable>of(
                () -> store.createTable("t"),
                () -> store.dropTable("t"),
                () -> store.insert("t", B),
                () -> store.get("t", r0),
                () -> store.delete("t", r0),
                () -> store.update("t", r0, B),
                () -> store.scan("t"),
                it::hasNext,
                () -> persistent.pageCount("t"))) {
            IllegalStateException ex = assertThrows(IllegalStateException.class, e);
            assertEquals("storage closed", ex.getMessage());
        }
        assertEquals(pool, persistent.pool());
    }

    @Test
    void poolOfCapacityOneWorksForAllOperations() {
        persistent.close();
        pool = new BufferPool(1);
        persistent = open(dir, catalog, pool);
        store = persistent;
        assertEquals(pool, persistent.pool());
        catalog.create(tSchema("u"));
        store.createTable("u");

        int n = PersistentStorage.ENTRIES_PER_DIR_PAGE + 10;
        for (int i = 0; i < n; i++) {
            store.insert("t", new Object[] {(long) i, "t" + i});
            assertNoPins(pool);
        }
        store.insert("u", new Object[] {100L, "u0"});
        store.insert("u", new Object[] {101L, "u1"});
        store.delete("t", new RID(1));
        store.update("t", new RID(2), new Object[] {2L, text(1500)});
        assertArrayEquals(new Object[] {2L, text(1500)}, store.get("t", new RID(2)));
        assertNoPins(pool);

        // ugniježđeni scan dviju tablica
        int pairs = 0;
        for (Iterator<Row> outer = store.scan("u"); outer.hasNext(); ) {
            Row u = outer.next();
            assertNoPins(pool);
            for (Iterator<Row> inner = store.scan("t"); inner.hasNext(); ) {
                Row t = inner.next();
                assertNoPins(pool);
                assertNotEquals(new RID(1), t.rid());
                pairs++;
            }
            assertTrue(u.values()[1].toString().startsWith("u"));
        }
        assertEquals(2 * (n - 1), pairs);
        assertTrue(pool.maxResidentCount() <= 1);

        catalog.drop("u");
        store.dropTable("u");
        reopen(1);
        assertEquals(n - 1, scanAll().size());
        assertTrue(pool.maxResidentCount() <= 1);
    }

    // ---------------------------------------------------------------- (9) jednakost s referencom

    @Test
    void randomOperationsMatchInMemoryReference() {
        StorageEngine ref = new InMemoryStorage(catalog);
        ref.createTable("t");
        Random rnd = new Random(42);
        List<RID> live = new ArrayList<>();
        for (int op = 1; op <= 3000; op++) {
            double p = rnd.nextDouble();
            if (live.isEmpty() || p < 0.5) {
                Object[] values = randomRow(rnd);
                RID r = store.insert("t", values);
                assertEquals(ref.insert("t", values), r);
                live.add(r);
            } else if (p < 0.75) {
                RID r = live.get(rnd.nextInt(live.size()));
                store.delete("t", r);
                ref.delete("t", r);
                live.remove(r); // evidencija testa, ne tablica
            } else {
                RID r = live.get(rnd.nextInt(live.size()));
                Object[] values = randomRow(rnd);
                store.update("t", r, values);
                ref.update("t", r, values);
            }
            if (op % 500 == 0) {
                assertSameRows(scanAll(ref, "t"), scanAll());
            }
        }
        assertSameRows(scanAll(ref, "t"), scanAll());
        assertNoPins(pool);
        assertTrue(pool.maxResidentCount() <= 8);

        reopen(2);
        assertSameRows(scanAll(ref, "t"), scanAll());
        assertTrue(pool.maxResidentCount() <= 2);
    }

    private static Object[] randomRow(Random rnd) {
        Long a = rnd.nextInt(10) == 0 ? null : rnd.nextLong();
        String b;
        if (rnd.nextInt(10) == 0) {
            b = null;
        } else {
            int len = rnd.nextInt(301);
            StringBuilder sb = new StringBuilder(len);
            for (int i = 0; i < len; i++) {
                int k = rnd.nextInt(30);
                sb.append(k < 26 ? (char) ('a' + k) : "čćžš".charAt(k - 26));
            }
            b = sb.toString();
        }
        return new Object[] {a, b};
    }
}
