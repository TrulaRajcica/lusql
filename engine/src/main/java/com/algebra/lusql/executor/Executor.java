package com.algebra.lusql.executor;

import com.algebra.lusql.analyzer.BoundAlterAddColumn;
import com.algebra.lusql.analyzer.BoundCreateIndex;
import com.algebra.lusql.analyzer.BoundCreateTable;
import com.algebra.lusql.analyzer.BoundDelete;
import com.algebra.lusql.analyzer.BoundDropTable;
import com.algebra.lusql.analyzer.BoundInsert;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.analyzer.BoundStatement;
import com.algebra.lusql.analyzer.BoundUpdate;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.planner.Planner;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/** Izvršava analizirane naredbe kroz Catalog i StorageEngine. Ne ponavlja validaciju. */
public final class Executor {

    private final Catalog catalog;
    private final StorageEngine storage;
    private final Planner planner;

    public Executor(Catalog catalog, StorageEngine storage) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.planner = new Planner(this.catalog, this.storage);
    }

    public Result execute(BoundStatement stmt) {
        return switch (stmt) {
            case BoundCreateTable c -> {
                catalog.create(c.schema());
                storage.createTable(c.schema().name());
                yield Result.ok();
            }
            case BoundDropTable d -> {
                if (d.exists()) {
                    storage.dropTable(d.table());
                    catalog.drop(d.table());
                }
                yield Result.ok();
            }
            case BoundAlterAddColumn a -> {
                catalog.addColumn(a.table(), a.column());
                yield Result.ok();
            }
            case BoundInsert i -> {
                for (Object[] row : i.rows()) {
                    storage.insert(i.table(), row);
                }
                yield Result.inserted(i.rows().size());
            }
            case BoundUpdate u -> update(u);
            case BoundDelete d -> delete(d);
            case BoundSelect s -> select(s);
            case BoundCreateIndex c -> {
                if (!(storage instanceof IndexedStorage indexed)) {
                    throw new IllegalStateException("indexes require IndexedStorage");
                }
                catalog.createIndex(c.def());
                indexed.createIndex(c.def()); // backfill
                yield Result.ok();
            }
        };
    }

    private Result select(BoundSelect s) {
        Operator op = planner.plan(s);
        List<Object[]> out = new ArrayList<>();
        op.open();
        try {
            Object[] row;
            while ((row = op.next()) != null) {
                out.add(row);
            }
        } finally {
            op.close();
        }
        return Result.rows(s.columnNames(), out);
    }

    private Result update(BoundUpdate u) {
        List<Row> hits = new ArrayList<>();
        Iterator<Row> it = storage.scan(u.table());
        while (it.hasNext()) {
            Row r = it.next();
            Object[] values = r.values();
            if (Evaluator.matches(u.where(), values)) {
                hits.add(new Row(r.rid(), values));
            }
        }
        int[] cols = u.columns();
        Object[] vals = u.values();
        for (Row r : hits) {
            Object[] novi = r.values();
            for (int i = 0; i < cols.length; i++) {
                novi[cols[i]] = vals[i];
            }
            storage.update(u.table(), r.rid(), novi);
        }
        return Result.updated(hits.size());
    }

    private Result delete(BoundDelete d) {
        List<RID> hits = new ArrayList<>();
        Iterator<Row> it = storage.scan(d.table());
        while (it.hasNext()) {
            Row r = it.next();
            if (Evaluator.matches(d.where(), r.values())) {
                hits.add(r.rid());
            }
        }
        for (RID rid : hits) {
            storage.delete(d.table(), rid);
        }
        return Result.deleted(hits.size());
    }
}
