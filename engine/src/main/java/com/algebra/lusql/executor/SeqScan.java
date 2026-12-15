package com.algebra.lusql.executor;

import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.Iterator;
import java.util.Objects;

/** Lijeno čita žive redove tablice; svaki open() uzima novi storage.scan iterator. */
public final class SeqScan implements Operator {

    private final StorageEngine storage;
    private final String table;
    private Iterator<Row> it;

    public SeqScan(StorageEngine storage, String table) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.table = Objects.requireNonNull(table, "table");
    }

    @Override
    public void open() {
        it = storage.scan(table);
    }

    @Override
    public Object[] next() {
        if (it == null) {
            throw new IllegalStateException("SeqScan is not open");
        }
        return it.hasNext() ? it.next().values() : null;
    }

    @Override
    public void close() {
        it = null;
    }

    @Override
    public String label() {
        return "SeqScan(" + table + ")";
    }
}
