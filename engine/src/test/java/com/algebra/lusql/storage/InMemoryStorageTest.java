package com.algebra.lusql.storage;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryStorageTest {

    private Catalog catalog;
    private StorageEngine store;

    private static TableSchema schema(String name) {
        return new TableSchema(name, List.of(
                new Column("a", Type.INTEGER, true),
                new Column("b", Type.TEXT, true)));
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        catalog.create(schema("t"));
        store = new InMemoryStorage(catalog);
    }

    private static StorageException.Kind kindOf(Runnable r) {
        return assertThrows(StorageException.class, r::run).kind();
    }

    @Test
    void insertAndGet() {
        store.createTable("t");
        RID r0 = store.insert("t", new Object[]{1L, "x"});
        RID r1 = store.insert("t", new Object[]{2L, null});
        assertEquals(0, r0.slot());
        assertEquals(1, r1.slot());
        assertArrayEquals(new Object[]{1L, "x"}, store.get("t", r0));
        Object[] second = store.get("t", r1);
        assertArrayEquals(new Object[]{2L, null}, second);
        assertNull(second[1]);
    }

    @Test
    void scanOrderAndEmpty() {
        store.createTable("t");
        Iterator<Row> empty = store.scan("t");
        assertFalse(empty.hasNext());
        assertThrows(NoSuchElementException.class, empty::next);

        store.insert("t", new Object[]{1L, "x"});
        store.insert("t", new Object[]{2L, null});
        Iterator<Row> it = store.scan("t");
        Row a = it.next();
        Row b = it.next();
        assertFalse(it.hasNext());
        assertThrows(NoSuchElementException.class, it::next);
        assertEquals(new RID(0), a.rid());
        assertEquals(new RID(1), b.rid());
        assertArrayEquals(new Object[]{1L, "x"}, a.values());
        assertArrayEquals(new Object[]{2L, null}, b.values());
    }

    @Test
    void copiesAreIsolated() {
        store.createTable("t");
        Object[] in = {1L, "x"};
        RID r = store.insert("t", in);
        in[0] = 99L;
        assertArrayEquals(new Object[]{1L, "x"}, store.get("t", r));
        Object[] out = store.get("t", r);
        out[1] = "changed";
        assertArrayEquals(new Object[]{1L, "x"}, store.get("t", r));
    }

    @Test
    void arityMismatch() {
        store.createTable("t");
        store.insert("t", new Object[]{1L, "x"});
        assertEquals(StorageException.Kind.ARITY_MISMATCH,
                kindOf(() -> store.insert("t", new Object[]{1L})));
        StorageException e = assertThrows(StorageException.class,
                () -> store.insert("t", new Object[]{1L, "x", 3L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e.kind());
        assertEquals("arity mismatch: t expects 2 values, got 3", e.getMessage());
        int count = 0;
        for (Iterator<Row> it = store.scan("t"); it.hasNext(); it.next()) count++;
        assertEquals(1, count);
        assertThrows(NullPointerException.class, () -> store.insert("t", null));
    }

    @Test
    void noSuchRow() {
        store.createTable("t");
        StorageException e = assertThrows(StorageException.class, () -> store.get("t", new RID(99)));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, e.kind());
        assertEquals("no such row: t#99", e.getMessage());
    }

    @Test
    void tableErrors() {
        // nije createTable-an
        StorageException e = assertThrows(StorageException.class, () -> store.insert("t", new Object[]{1L, "x"}));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, e.kind());
        assertEquals("no such table: t", e.getMessage());
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.scan("t")));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.get("t", new RID(0))));
        // nije u Catalogu
        StorageException e2 = assertThrows(StorageException.class, () -> store.scan("zz"));
        assertEquals("no such table: zz", e2.getMessage());
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.createTable("zz")));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.dropTable("t")));
        store.createTable("t");
        assertEquals(StorageException.Kind.TABLE_EXISTS, kindOf(() -> store.createTable("t")));
    }

    @Test
    void dropAndRecreate() {
        store.createTable("t");
        store.insert("t", new Object[]{1L, "x"});
        store.dropTable("t");
        assertEquals(StorageException.Kind.NO_SUCH_TABLE,
                kindOf(() -> store.insert("t", new Object[]{1L, "x"})));
        catalog.drop("t");
        catalog.create(schema("t"));
        store.createTable("t");
        assertFalse(store.scan("t").hasNext());
        assertEquals(0, store.insert("t", new Object[]{5L, "y"}).slot());
    }

    @Test
    void tablesAreIndependent() {
        catalog.create(schema("u"));
        store.createTable("t");
        store.createTable("u");
        assertEquals(0, store.insert("t", new Object[]{1L, "a"}).slot());
        assertEquals(0, store.insert("u", new Object[]{2L, "b"}).slot());
        assertEquals(1, store.insert("t", new Object[]{3L, "c"}).slot());
        assertEquals(1, store.insert("u", new Object[]{4L, "d"}).slot());
        assertArrayEquals(new Object[]{2L, "b"}, store.get("u", new RID(0)));
    }

    @Test
    void insertDuringScanNotVisited() {
        store.createTable("t");
        store.insert("t", new Object[]{1L, "a"});
        store.insert("t", new Object[]{2L, "b"});
        Iterator<Row> it = store.scan("t");
        int seen = 0;
        while (it.hasNext()) {
            it.next();
            seen++;
            store.insert("t", new Object[]{10L + seen, "n"});
        }
        assertEquals(2, seen);
    }

    @Test
    void manyRowsWithBoxedLongs() {
        store.createTable("t");
        for (int i = 0; i < 1000; i++) {
            store.insert("t", new Object[]{(long) (i + 1000), "v"});
        }
        for (int i = 0; i < 1000; i++) {
            assertTrue(store.get("t", new RID(i))[0].equals((long) (i + 1000)));
        }
    }
}
