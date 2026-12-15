package com.algebra.lusql.executor;

import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.index.Index;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.StorageException;
import com.algebra.lusql.storage.StorageEngine;
import java.util.List;
import java.util.Objects;

/**
 * Unutarnja strana indeksnog joina: za ključ postavljen s bind() open() uzima snimku
 * index.lookup(key), a next() čita redove iz storagea uz provjeru zastarjelosti kao IndexScan.
 * NULL ključ nikad ne spaja (prolaz bez redova). Re-openable; bind() vrijedi do sljedećeg bind().
 */
public final class IndexLookup implements Operator {

    private final StorageEngine storage;
    private final IndexDef def;
    private final Index index;
    private final int column;
    private boolean bound;
    private Object key;
    private List<RID> rids;
    private int pos;

    public IndexLookup(StorageEngine storage, IndexDef def, Index index, int column) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.def = Objects.requireNonNull(def, "def");
        this.index = Objects.requireNonNull(index, "index");
        if (column < 0) {
            throw new IllegalArgumentException("column must be >= 0: " + column);
        }
        this.column = column;
    }

    /** Postavlja ključ sljedećeg prolaza (null je dopušten i daje prazan prolaz). */
    public void bind(Object key) {
        this.key = key;
        this.bound = true;
    }

    @Override
    public void open() {
        if (!bound) {
            throw new IllegalStateException("IndexLookup has no bound key");
        }
        rids = key == null ? List.of() : List.copyOf(index.lookup(key));
        pos = 0;
    }

    @Override
    public Object[] next() {
        if (rids == null) {
            throw new IllegalStateException("IndexLookup is not open");
        }
        if (pos >= rids.size()) {
            return null;
        }
        RID rid = rids.get(pos++);
        Object[] row;
        try {
            row = storage.get(def.table(), rid);
        } catch (StorageException e) {
            if (e.kind() == StorageException.Kind.NO_SUCH_ROW) {
                throw stale(rid);
            }
            throw e;
        }
        if (column >= row.length || !Values.eq(row[column], key).isTrue()) {
            throw stale(rid);
        }
        return row;
    }

    private IllegalStateException stale(RID rid) {
        return new IllegalStateException("stale index entry: " + def.name() + " -> " + def.table()
                + "#" + rid.slot());
    }

    @Override
    public void close() {
        rids = null;
        pos = 0;
    }

    @Override
    public String label() {
        return "IndexLookup(" + def.table() + ", " + def.name() + ", " + def.column() + " = ?)";
    }
}
