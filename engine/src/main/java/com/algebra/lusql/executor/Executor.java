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
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.planner.Planner;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

/**
 * Izvršava analizirane naredbe kroz Catalog i StorageEngine. Ne ponavlja validaciju.
 *
 * <p>DDL je "catalog first": nakon uspješne promjene Cataloga poziva se {@link CatalogSink}
 * (trajna shema), a tek zatim se mijenja pohrana redova. DROP TABLE zato prvo zaboravlja
 * tablicu u Catalogu i na disku, pa tek onda briše pohranu (prekid ostavlja samo siroče).
 * DML i SELECT nikad ne zovu sink. Iznimka iz {@code sink.save} se propušta bez rollbacka
 * Cataloga: I/O greška pri zapisu sheme je fatalna.
 *
 * <p>CREATE INDEX ima redoslijed izgradnja -&gt; catalog -&gt; sink -&gt; registracija: indeks se
 * najprije izgradi i napuni bez registracije ({@link IndexedStorage#prepareIndex}), zatim se
 * definicija upisuje u Catalog, poziva se sink i tek tada se indeks registrira u pohrani, pa
 * neuspjela izgradnja ne ostavlja definiciju indeksa bez indeksa.
 */
public final class Executor {

    private final Catalog catalog;
    private final StorageEngine storage;
    private final CatalogSink sink;
    private final Planner planner;

    public Executor(Catalog catalog, StorageEngine storage) {
        this(catalog, storage, CatalogSink.NONE);
    }

    public Executor(Catalog catalog, StorageEngine storage, CatalogSink sink) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.planner = new Planner(this.catalog, this.storage);
    }

    public Result execute(BoundStatement stmt) {
        return switch (stmt) {
            case BoundCreateTable c -> {
                catalog.create(c.schema());
                sink.save(catalog);
                storage.createTable(c.schema().name());
                yield Result.ok();
            }
            case BoundDropTable d -> {
                if (d.exists()) {
                    catalog.drop(d.table());
                    sink.save(catalog);
                    storage.dropTable(d.table());
                }
                yield Result.ok();
            }
            case BoundAlterAddColumn a -> {
                catalog.addColumn(a.table(), a.column());
                sink.save(catalog);
                yield Result.ok();
            }
            case BoundInsert i -> {
                // validate-then-apply: svi redovi se provjere prije prvog zapisa
                for (Object[] row : i.rows()) {
                    storage.checkRow(i.table(), row);
                }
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
                // backfill prije Cataloga: neuspjeh ne mijenja Catalog, sink ni registar indeksa
                IndexedStorage.PreparedIndex p = indexed.prepareIndex(c.def());
                catalog.createIndex(c.def());
                sink.save(catalog);
                p.commit(); // registracija tek nakon savea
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
        // validate-then-apply: svi novi redovi se izgrade i provjere prije prvog zapisa
        List<Object[]> noviRedovi = new ArrayList<>(hits.size());
        for (Row r : hits) {
            Object[] novi = r.values();
            for (int i = 0; i < cols.length; i++) {
                novi[cols[i]] = vals[i];
            }
            storage.checkRow(u.table(), novi);
            noviRedovi.add(novi);
        }
        for (int k = 0; k < hits.size(); k++) {
            storage.update(u.table(), hits.get(k).rid(), noviRedovi.get(k));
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
