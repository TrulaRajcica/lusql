package com.algebra.lusql.storage;

import com.algebra.lusql.catalog.Catalog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Pohrana redova u memoriji nad Catalogom.
 *
 * <p>Odluka 'pad NULL on read' (S-105): ALTER ADD COLUMN ne prepisuje pohranjene redove.
 * get i scan pri čitanju vraćaju kopiju duljine trenutne arity iz Cataloga, pa stari redovi
 * u novim stupcima dobivaju null. insert i update i dalje traže punu trenutnu arity.
 */
public final class InMemoryStorage implements StorageEngine {

    private final Catalog catalog;
    private final Map<String, List<Object[]>> tables = new HashMap<>();

    public InMemoryStorage(Catalog catalog) {
        this.catalog = Objects.requireNonNull(catalog);
    }

    private List<Object[]> rowsOf(String table) {
        List<Object[]> rows = tables.get(table);
        if (rows == null || !catalog.exists(table)) {
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE, "no such table: " + table);
        }
        return rows;
    }

    @Override
    public void createTable(String table) {
        if (!catalog.exists(table)) {
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE, "no such table: " + table);
        }
        if (tables.containsKey(table)) {
            throw new StorageException(StorageException.Kind.TABLE_EXISTS, "table already exists: " + table);
        }
        tables.put(table, new ArrayList<>());
    }

    @Override
    public void dropTable(String table) {
        if (!tables.containsKey(table)) {
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE, "no such table: " + table);
        }
        tables.remove(table);
    }

    @Override
    public RID insert(String table, Object[] row) {
        List<Object[]> rows = rowsOf(table);
        Objects.requireNonNull(row);
        int n = catalog.get(table).arity();
        if (row.length != n) {
            throw new StorageException(StorageException.Kind.ARITY_MISMATCH,
                    "arity mismatch: " + table + " expects " + n + " values, got " + row.length);
        }
        rows.add(row.clone());
        return new RID(rows.size() - 1);
    }

    /**
     * Vraća indeks živog slota ili baca NO_SUCH_ROW. Tombstone = null element liste;
     * obrisani slotovi se nikad ne uklanjaju ni ponovno koriste, pa RID-ovi ostaju stabilni.
     */
    private static int liveSlot(String table, List<Object[]> rows, RID rid) {
        int slot = rid.slot();
        if (slot >= rows.size() || rows.get(slot) == null) {
            throw new StorageException(StorageException.Kind.NO_SUCH_ROW,
                    "no such row: " + table + "#" + slot);
        }
        return slot;
    }

    @Override
    public Object[] get(String table, RID rid) {
        List<Object[]> rows = rowsOf(table);
        Objects.requireNonNull(rid);
        int slot = liveSlot(table, rows, rid);
        return padded(table, slot, rows.get(slot));
    }

    /** Odluka 'pad NULL on read': vraća kopiju duljine trenutne arity; pohranjeni red se ne mijenja. */
    private Object[] padded(String table, int slot, Object[] stored) {
        int n = catalog.get(table).arity();
        if (stored.length > n) {
            throw new IllegalStateException("stored row longer than schema: " + table + "#" + slot);
        }
        return Arrays.copyOf(stored, n);
    }

    @Override
    public void delete(String table, RID rid) {
        List<Object[]> rows = rowsOf(table);
        Objects.requireNonNull(rid);
        int slot = liveSlot(table, rows, rid);
        rows.set(slot, null); // tombstone: slot ostaje, nikad List.remove
    }

    @Override
    public void update(String table, RID rid, Object[] row) {
        List<Object[]> rows = rowsOf(table);
        Objects.requireNonNull(rid);
        Objects.requireNonNull(row);
        int slot = liveSlot(table, rows, rid);
        int n = catalog.get(table).arity();
        if (row.length != n) {
            throw new StorageException(StorageException.Kind.ARITY_MISMATCH,
                    "arity mismatch: " + table + " expects " + n + " values, got " + row.length);
        }
        // sve provjere su prošle: tek sada mutacija, RID ostaje isti
        rows.set(slot, row.clone());
    }

    @Override
    public Iterator<Row> scan(String table) {
        List<Object[]> rows = rowsOf(table);
        int end = rows.size();
        return new Iterator<>() {
            private int next = 0;

            /** Lijeno preskače tombstoneove u trenutku posjeta. */
            private void skipDeleted() {
                while (next < end && rows.get(next) == null) {
                    next++;
                }
            }

            @Override
            public boolean hasNext() {
                skipDeleted();
                return next < end;
            }

            @Override
            public Row next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                int slot = next++;
                return new Row(new RID(slot), padded(table, slot, rows.get(slot)));
            }
        };
    }
}
