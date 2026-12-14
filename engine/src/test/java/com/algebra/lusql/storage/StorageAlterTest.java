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

class StorageAlterTest {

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

    private List<Row> scanAll() {
        List<Row> out = new ArrayList<>();
        for (Iterator<Row> it = store.scan("t"); it.hasNext(); ) {
            out.add(it.next());
        }
        return out;
    }

    private void addC() {
        catalog.addColumn("t", new Column("c", Type.BOOLEAN, true));
    }

    @Test
    void oldRowsReadNewColumnAsNull() {
        RID r1 = store.insert("t", new Object[]{1L, "x"});
        RID r2 = store.insert("t", new Object[]{2L, "y"});
        addC();
        assertArrayEquals(new Object[]{1L, "x", null}, store.get("t", r1));
        assertArrayEquals(new Object[]{2L, "y", null}, store.get("t", r2));
        List<Row> rows = scanAll();
        assertEquals(2, rows.size());
        assertArrayEquals(new Object[]{1L, "x", null}, rows.get(0).values());
        assertArrayEquals(new Object[]{2L, "y", null}, rows.get(1).values());
    }

    @Test
    void insertAfterAlterNeedsFullArity() {
        addC();
        RID r = store.insert("t", new Object[]{3L, "z", true});
        assertArrayEquals(new Object[]{3L, "z", true}, store.get("t", r));
        StorageException e = assertThrows(StorageException.class,
                () -> store.insert("t", new Object[]{4L, "w"}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e.kind());
        assertEquals("arity mismatch: t expects 3 values, got 2", e.getMessage());
    }

    @Test
    void updateOldRow() {
        RID r = store.insert("t", new Object[]{1L, "x"});
        addC();
        store.update("t", r, new Object[]{1L, "x", false});
        assertArrayEquals(new Object[]{1L, "x", false}, store.get("t", r));
    }

    @Test
    void updateWithOldArityFailsAndKeepsRow() {
        RID r = store.insert("t", new Object[]{1L, "x"});
        addC();
        StorageException e = assertThrows(StorageException.class,
                () -> store.update("t", r, new Object[]{1L, "x"}));
        assertEquals(StorageException.Kind.ARITY_MISMATCH, e.kind());
        assertArrayEquals(new Object[]{1L, "x", null}, store.get("t", r));
    }

    @Test
    void twoAlters() {
        RID old = store.insert("t", new Object[]{1L, "x"});
        addC();
        RID mid = store.insert("t", new Object[]{3L, "z", true});
        catalog.addColumn("t", new Column("d", Type.TEXT, true));
        assertArrayEquals(new Object[]{1L, "x", null, null}, store.get("t", old));
        assertArrayEquals(new Object[]{3L, "z", true, null}, store.get("t", mid));
    }

    @Test
    void deleteOldRowAfterAlter() {
        RID r1 = store.insert("t", new Object[]{1L, "x"});
        RID r2 = store.insert("t", new Object[]{2L, "y"});
        RID r3 = store.insert("t", new Object[]{3L, "z"});
        addC();
        store.delete("t", r1);
        assertEquals(StorageException.Kind.NO_SUCH_ROW,
                assertThrows(StorageException.class, () -> store.get("t", r1)).kind());
        assertArrayEquals(new Object[]{2L, "y", null}, store.get("t", r2));
        assertArrayEquals(new Object[]{3L, "z", null}, store.get("t", r3));
        assertEquals(2, scanAll().size());
    }

    @Test
    void lengthsMatchCatalogArity() {
        RID r = store.insert("t", new Object[]{1L, "x"});
        addC();
        int n = catalog.get("t").arity();
        assertEquals(n, store.get("t", r).length);
        for (Row row : scanAll()) {
            assertEquals(n, row.values().length);
        }
    }
}
