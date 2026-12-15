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
import com.algebra.lusql.storage.StorageException;
import java.util.List;

/** Uska fasada: parser -> analyzer -> executor. Jedina površina koju koriste CLI/UI. */
public final class Engine {

    private final Catalog catalog;
    private final Analyzer analyzer;
    private final Executor executor;
    private final Planner planner;

    public Engine() {
        this.catalog = new Catalog();
        IndexedStorage storage = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        this.analyzer = new Analyzer(catalog);
        this.executor = new Executor(catalog, storage);
        this.planner = new Planner(catalog, storage);
    }

    public Result execute(String sql) {
        try {
            return executor.execute(analyzer.analyze(Parser.parse(sql)));
        } catch (ParseException | AnalysisException | CatalogException | StorageException e) {
            throw new SqlException(e.getMessage(), e);
        }
    }

    /** Stablo plana za SELECT; ne mijenja podatke ni catalog. */
    public String explain(String sql) {
        try {
            Statement stmt = Parser.parse(sql);
            if (!(stmt instanceof SelectStmt)) {
                throw new SqlException("plan is only available for SELECT", null);
            }
            BoundStatement bound = analyzer.analyze(stmt);
            return planner.explain((BoundSelect) bound);
        } catch (ParseException | AnalysisException | CatalogException | StorageException e) {
            throw new SqlException(e.getMessage(), e);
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
