package com.algebra.lusql.executor;

import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.index.Index;
import com.algebra.lusql.index.IndexCondition;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.StorageEngine;
import com.algebra.lusql.storage.StorageException;
import java.util.List;
import java.util.Objects;

/**
 * Čita redove tablice preko indeksa. open() uzima snimku RID-ova iz indeksa; next() svaki RID
 * čita iz storagea i provjerava da red stvarno zadovoljava uvjet. Zastarjeli unos (obrisan red
 * ili vrijednost izvan uvjeta) je glasna greška, nikad tihi krivi red.
 */
public final class IndexScan implements Operator {

    private final StorageEngine storage;
    private final IndexDef def;
    private final Index index;
    private final int column;
    private final IndexCondition condition;
    private List<RID> rids;
    private int pos;

    public IndexScan(StorageEngine storage, IndexDef def, Index index, int column, IndexCondition condition) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.def = Objects.requireNonNull(def, "def");
        this.index = Objects.requireNonNull(index, "index");
        this.condition = Objects.requireNonNull(condition, "condition");
        if (column < 0) {
            throw new IllegalArgumentException("column must be >= 0: " + column);
        }
        this.column = column;
    }

    public IndexDef def() {
        return def;
    }

    public IndexCondition condition() {
        return condition;
    }

    @Override
    public void open() {
        rids = List.copyOf(condition.probe(index));
        pos = 0;
    }

    @Override
    public Object[] next() {
        if (rids == null) {
            throw new IllegalStateException("IndexScan is not open");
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
        if (column >= row.length || !condition.matches(row[column])) {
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
        return "IndexScan(" + def.table() + ", " + def.name() + ", " + condition.describe(def.column()) + ")";
    }
}
