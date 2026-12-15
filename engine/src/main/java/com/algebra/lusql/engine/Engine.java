package com.algebra.lusql.engine;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.analyzer.BoundStatement;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.parser.SelectStmt;
import com.algebra.lusql.parser.Statement;
import com.algebra.lusql.planner.Planner;
import com.algebra.lusql.catalog.CatalogException;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.ParseException;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RowTooLargeException;
import com.algebra.lusql.storage.StorageException;
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.storage.persist.BufferPool;
import com.algebra.lusql.storage.persist.CatalogFile;
import com.algebra.lusql.storage.persist.PersistentStorage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** Uska fasada: parser -> analyzer -> executor. Jedina površina koju koriste CLI/UI. */
public final class Engine implements AutoCloseable {

    public static final int DEFAULT_POOL_PAGES = 64;

    private final Catalog catalog;
    private final Analyzer analyzer;
    private final Executor executor;
    private final Planner planner;
    private final PersistentStorage persistent; // null za in-memory
    private final BufferPool pool;              // null za in-memory
    private boolean closed;

    public Engine() {
        this(new Catalog(), null, null, null, null);
    }

    private Engine(Catalog catalog, IndexedStorage storage, PersistentStorage persistent,
            BufferPool pool, CatalogSink sink) {
        this.catalog = catalog;
        IndexedStorage st = storage != null ? storage
                : new IndexedStorage(catalog, new InMemoryStorage(catalog));
        this.persistent = persistent;
        this.pool = pool;
        this.analyzer = new Analyzer(catalog);
        this.executor = sink == null ? new Executor(catalog, st) : new Executor(catalog, st, sink);
        this.planner = new Planner(catalog, st);
    }

    /** Otvara bazu: catalog -> stranice na zahtjev -> rebuild indeksa iz definicija. */
    public static Engine open(Path dir, int poolPages) {
        if (poolPages < 1) {
            throw new IllegalArgumentException("buffer pool capacity must be >= 1");
        }
        PersistentStorage persistent = null;
        try {
            try {
                Files.createDirectories(dir);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Catalog catalog = CatalogFile.load(dir);
            BufferPool pool = new BufferPool(poolPages);
            persistent = new PersistentStorage(dir, catalog, pool);
            IndexedStorage storage = new IndexedStorage(catalog, persistent);
            for (String t : catalog.tableNames()) {
                for (IndexDef def : catalog.indexes(t)) {
                    storage.createIndex(def);
                }
            }
            return new Engine(catalog, storage, persistent, pool, CatalogFile.sink(dir));
        } catch (RuntimeException e) {
            if (persistent != null) {
                try {
                    persistent.close();
                } catch (RuntimeException suppressed) {
                    e.addSuppressed(suppressed);
                }
            }
            throw e;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (persistent != null) {
            persistent.close();
        }
    }

    public Optional<BufferPool> bufferPool() {
        return Optional.ofNullable(pool);
    }

    public String stats() {
        if (pool == null) {
            return "buffer pool: none (in-memory storage)";
        }
        return "buffer pool: capacity=" + pool.capacity() + " resident=" + pool.residentCount()
                + " max_resident=" + pool.maxResidentCount() + " hits=" + pool.hits()
                + " misses=" + pool.misses() + " evictions=" + pool.evictions();
    }

    private void ensureOpen() {
        if (closed && persistent != null) {
            throw new IllegalStateException("engine closed");
        }
    }

    public Result execute(String sql) {
        ensureOpen();
        try {
            return executor.execute(analyzer.analyze(Parser.parse(sql)));
        } catch (ParseException | AnalysisException | CatalogException | StorageException
                | RowTooLargeException e) {
            throw new SqlException(e.getMessage(), e);
        } catch (StackOverflowError e) {
            // zaštitna mreža za puteve koji nisu iterativni (npr. equals/hashCode/toString recorda)
            throw new SqlException("statement too complex", null);
        }
    }

    /** Stablo plana za SELECT; ne mijenja podatke ni catalog. */
    public String explain(String sql) {
        ensureOpen();
        try {
            Statement stmt = Parser.parse(sql);
            if (!(stmt instanceof SelectStmt)) {
                throw new SqlException("plan is only available for SELECT", null);
            }
            BoundStatement bound = analyzer.analyze(stmt);
            return planner.explain((BoundSelect) bound);
        } catch (ParseException | AnalysisException | CatalogException | StorageException e) {
            throw new SqlException(e.getMessage(), e);
        } catch (StackOverflowError e) {
            throw new SqlException("statement too complex", null);
        }
    }

    public List<String> tableNames() {
        return catalog.tableNames();
    }

    public String schemaSql(String table) {
        TableSchema schema;
        try {
            schema = catalog.get(table);
        } catch (CatalogException e) {
            throw new SqlException(e.getMessage(), e);
        }
        StringBuilder sb = new StringBuilder("CREATE TABLE ").append(schema.name()).append(" (");
        List<Column> cols = schema.columns();
        for (int i = 0; i < cols.size(); i++) {
            Column c = cols.get(i);
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(c.name()).append(' ').append(c.type().name());
            if (!c.nullable()) {
                sb.append(" NOT NULL");
            }
        }
        return sb.append(");").toString();
    }
}
