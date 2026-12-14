package com.algebra.lusql.storage;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StorageDeleteUpdateTest {

    private static final Object[] A = {1L, "a"};
    private static final Object[] B = {2L, "b"};
    private static final Object[] C = {3L, "c"};
    private static final Object[] D = {4L, "d"};

    private Catalog catalog;
    private StorageEngine store;

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        catalog.create(new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, true),
                new Column("b", Type.TEXT, true))));
        store = new InMemoryStorage(catalog);
        store.createTable("t");
    }

    private static StorageException.Kind kindOf(Runnable r) {
        return assertThrows(StorageException.class, r::run).kind();
    }

    private List<Row> scanAll() {
        List<Row> out = new ArrayList<>();
        for (Iterator<Row> it = store.scan("t"); it.hasNext(); ) {
            out.add(it.next());
        }
        return out;
    }

    @Test
    void deleteInMiddleKeepsOtherRidsValid() {
        RID rid0 = store.insert("t", A);
        RID rid1 = store.insert("t", B);
        RID rid2 = store.insert("t", C);
        store.delete("t", rid1);

        // (1)
        assertArrayEquals(A, store.get("t", rid0));
        assertArrayEquals(C, store.get("t", rid2));
        StorageException e = assertThrows(StorageException.class, () -> store.get("t", rid1));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, e.kind());
        assertEquals("no such row: t#1", e.getMessage());

        // (2)
        assertEquals(List.of(new Row(new RID(0), A), new Row(new RID(2), C)), scanAll());

        // (3)
        RID rid3 = store.insert("t", D);
        assertEquals(3, rid3.slot());
        assertArrayEquals(D, store.get("t", rid3));

        // (4)
        assertEquals(StorageException.Kind.NO_SUCH_ROW, kindOf(() -> store.delete("t", rid1)));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, kindOf(() -> store.delete("t", new RID(50))));
        assertEquals(3, scanAll().size());
    }

    @Test
    void updateKeepsRid() {
        store.insert("t", A);
        RID rid1 = store.insert("t", B);
        RID rid2 = store.insert("t", C);
        store.delete("t", rid1);
        int liveBefore = scanAll().size();

        // (5)
        Object[] cPrime = {33L, null};
        store.update("t", rid2, cPrime);
        assertArrayEquals(cPrime, store.get("t", rid2));
        List<Row> rows = scanAll();
        assertEquals(liveBefore, rows.size());
        assertEquals(new Row(new RID(2), cPrime), rows.get(1));
    }

    @Test
    void failedUpdateChangesNothing() {
        RID rid0 = store.insert("t", A);
        RID rid1 = store.insert("t", B);
        store.delete("t", rid1);

        // (6)
        assertEquals(StorageException.Kind.NO_SUCH_ROW,
                kindOf(() -> store.update("t", rid1, new Object[]{9L, "z"})));
        assertEquals(StorageException.Kind.NO_SUCH_ROW, kindOf(() -> store.get("t", rid1)));

        StorageException e = assertThrows(StorageException.class,
                () -> store.update("t", rid0, new Object[]{9L}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e.kind());
        assertEquals("arity mismatch: t expects 2 values, got 1", e.getMessage());
        assertArrayEquals(A, store.get("t", rid0));

        assertThrows(NullPointerException.class, () -> store.update("t", rid0, null));
        assertArrayEquals(A, store.get("t", rid0));
        assertThrows(NullPointerException.class, () -> store.update("t", null, new Object[]{9L, "z"}));
        assertThrows(NullPointerException.class, () -> store.delete("t", null));
        assertArrayEquals(A, store.get("t", rid0));

        Object[] in = {7L, "seven"};
        store.update("t", rid0, in);
        in[0] = 99L;
        in[1] = "mutated";
        assertArrayEquals(new Object[]{7L, "seven"}, store.get("t", rid0));
    }

    @Test
    void deleteAllThenInsert() {
        // (7)
        RID r0 = store.insert("t", A);
        RID r1 = store.insert("t", B);
        RID r2 = store.insert("t", C);
        store.delete("t", r1);
        store.delete("t", r0);
        store.delete("t", r2);
        assertTrue(scanAll().isEmpty());
        assertFalse(store.scan("t").hasNext());
        assertEquals(3, store.insert("t", D).slot());
        assertEquals(List.of(new Row(new RID(3), D)), scanAll());
    }

    @Test
    void deleteDuringScan() {
        // (8)
        store.insert("t", A);
        RID rid1 = store.insert("t", B);
        RID rid2 = store.insert("t", C);
        Iterator<Row> it = store.scan("t");
        Row first = it.next();
        assertEquals(new Row(new RID(0), A), first);
        store.delete("t", rid2);
        List<Row> rest = new ArrayList<>();
        while (it.hasNext()) {
            rest.add(it.next());
        }
        assertEquals(List.of(new Row(rid1, B)), rest);

        // obrisan red iza hasNext() koji ga je već našao ne smije baciti iznimku pri lijenom traženju
        Iterator<Row> it2 = store.scan("t");
        assertTrue(it2.hasNext());
        assertEquals(new Row(new RID(0), A), it2.next());
        store.delete("t", rid1);
        assertFalse(it2.hasNext());
    }

    @Test
    void updateDuringScanShowsNewValues() {
        store.insert("t", A);
        RID rid1 = store.insert("t", B);
        Iterator<Row> it = store.scan("t");
        it.next();
        store.update("t", rid1, D);
        assertEquals(new Row(rid1, D), it.next());
        assertFalse(it.hasNext());
    }

    @Test
    void thousandRowsDeleteEvens() {
        // (9)
        for (int i = 0; i < 1000; i++) {
            assertEquals(i, store.insert("t", new Object[]{(long) i, "v"}).slot());
        }
        for (int i = 0; i < 1000; i += 2) {
            store.delete("t", new RID(i));
        }
        for (int i = 1; i < 1000; i += 2) {
            assertTrue(store.get("t", new RID(i))[0].equals((long) i));
        }
        for (int i = 0; i < 1000; i += 2) {
            final int slot = i;
            assertEquals(StorageException.Kind.NO_SUCH_ROW, kindOf(() -> store.get("t", new RID(slot))));
        }
        List<Row> rows = scanAll();
        assertEquals(500, rows.size());
        for (Row r : rows) {
            assertTrue(r.get(0).equals((long) r.rid().slot()));
            assertEquals(1, r.rid().slot() % 2);
        }
    }

    @Test
    void noSuchTable() {
        // (10)
        RID r = store.insert("t", A);
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.delete("zz", r)));
        StorageException e = assertThrows(StorageException.class,
                () -> store.update("zz", r, new Object[]{1L, "x"}));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, e.kind());
        assertEquals("no such table: zz", e.getMessage());

        catalog.create(new TableSchema("u", List.of(new Column("a", Type.INTEGER, true))));
        // u Catalogu, ali bez createTable
        assertEquals(StorageException.Kind.NO_SUCH_TABLE, kindOf(() -> store.delete("u", new RID(0))));
        assertEquals(StorageException.Kind.NO_SUCH_TABLE,
                kindOf(() -> store.update("u", new RID(0), new Object[]{1L})));
        assertArrayEquals(A, store.get("t", r));
    }
}
