package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogException;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.parser.AlterTableAddColumnStmt;
import com.algebra.lusql.parser.Assignment;
import com.algebra.lusql.parser.ColumnDef;
import com.algebra.lusql.parser.ColumnRef;
import com.algebra.lusql.parser.CreateIndexStmt;
import com.algebra.lusql.parser.CreateTableStmt;
import com.algebra.lusql.parser.DeleteStmt;
import com.algebra.lusql.parser.DropTableStmt;
import com.algebra.lusql.parser.InsertStmt;
import com.algebra.lusql.parser.JoinClause;
import com.algebra.lusql.parser.Literal;
import com.algebra.lusql.parser.SelectStmt;
import com.algebra.lusql.parser.Statement;
import com.algebra.lusql.parser.UpdateStmt;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Validate-then-apply: svaka naredba se potpuno veže i provjeri prema Catalogu prije nego
 * executor dotakne ijedan red. Catalog se samo čita (nikad create/drop/addColumn) i veže se
 * pri svakom pozivu (nema cache-a). Prva greška pobjeđuje; sve greške su AnalysisException.
 */
public final class Analyzer {

    private final Catalog catalog;

    public Analyzer(Catalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    public BoundStatement analyze(Statement stmt) {
        Objects.requireNonNull(stmt, "stmt");
        return switch (stmt) {
            case CreateTableStmt s -> analyzeCreate(s);
            case DropTableStmt s -> analyzeDrop(s);
            case AlterTableAddColumnStmt s -> analyzeAlter(s);
            case InsertStmt s -> analyzeInsert(s);
            case UpdateStmt s -> analyzeUpdate(s);
            case DeleteStmt s -> analyzeDelete(s);
            case SelectStmt s -> analyzeSelect(s);
            case CreateIndexStmt s -> analyzeCreateIndex(s);
        };
    }

    /** Redom: tablica, stupac, jedinstveno ime indeksa. Catalog se samo čita. */
    private BoundStatement analyzeCreateIndex(CreateIndexStmt s) {
        TableSchema schema = table(s.table());
        if (!schema.hasColumn(s.column())) {
            throw new AnalysisException("no such column: " + s.column());
        }
        if (catalog.indexExists(s.name())) {
            throw new AnalysisException("index already exists: " + s.name());
        }
        return new BoundCreateIndex(new IndexDef(s.name(), s.table(), s.column(), s.kind()));
    }

    private TableSchema table(String name) {
        if (!catalog.exists(name)) {
            throw new AnalysisException("no such table: " + name);
        }
        return catalog.get(name);
    }

    private BoundStatement analyzeCreate(CreateTableStmt s) {
        if (catalog.exists(s.table())) {
            throw new AnalysisException("table already exists: " + s.table());
        }
        List<Column> columns = new ArrayList<>(s.columns().size());
        for (ColumnDef def : s.columns()) {
            columns.add(new Column(def.name(), def.type(), def.nullable()));
        }
        try {
            return new BoundCreateTable(new TableSchema(s.table(), columns));
        } catch (CatalogException e) {
            throw new AnalysisException(e.getMessage());
        }
    }

    private BoundStatement analyzeDrop(DropTableStmt s) {
        boolean exists = catalog.exists(s.table());
        if (!exists && !s.ifExists()) {
            throw new AnalysisException("no such table: " + s.table());
        }
        return new BoundDropTable(s.table(), exists);
    }

    private BoundStatement analyzeAlter(AlterTableAddColumnStmt s) {
        TableSchema schema = table(s.table());
        ColumnDef def = s.column();
        if (!def.nullable()) {
            throw new AnalysisException("invalid schema: added column " + def.name() + " must be nullable");
        }
        if (schema.hasColumn(def.name())) {
            throw new AnalysisException("duplicate column: " + def.name());
        }
        return new BoundAlterAddColumn(s.table(), new Column(def.name(), def.type(), def.nullable()));
    }

    private BoundStatement analyzeInsert(InsertStmt s) {
        TableSchema schema = table(s.table());

        // Popis ciljnih stupaca kao indeksi sheme.
        int[] targets;
        if (s.columns().isEmpty()) {
            targets = new int[schema.arity()];
            for (int i = 0; i < targets.length; i++) {
                targets[i] = i;
            }
        } else {
            targets = new int[s.columns().size()];
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < targets.length; i++) {
                String name = s.columns().get(i);
                if (!schema.hasColumn(name)) {
                    throw new AnalysisException("no such column: " + name);
                }
                if (!seen.add(name)) {
                    throw new AnalysisException("duplicate column: " + name);
                }
                targets[i] = schema.indexOf(name);
            }
        }

        // Izostavljeni stupci dobivaju null; to nije dopušteno za NOT NULL stupce.
        boolean[] covered = new boolean[schema.arity()];
        for (int t : targets) {
            covered[t] = true;
        }
        for (int i = 0; i < covered.length; i++) {
            Column c = schema.columns().get(i);
            if (!covered[i] && !c.nullable()) {
                throw new AnalysisException("null value in non-nullable column: " + c.name());
            }
        }

        List<Object[]> rows = new ArrayList<>(s.rows().size());
        for (List<Literal> values : s.rows()) {
            if (values.size() != targets.length) {
                throw new AnalysisException("value count mismatch: expected " + targets.length
                        + " values, got " + values.size());
            }
            Object[] row = new Object[schema.arity()];
            for (int i = 0; i < targets.length; i++) {
                Column c = schema.columns().get(targets[i]);
                Literal lit = values.get(i);
                checkValue(c, lit);
                row[targets[i]] = lit.value();
            }
            rows.add(row);
        }
        return new BoundInsert(s.table(), rows);
    }

    private BoundStatement analyzeUpdate(UpdateStmt s) {
        TableSchema schema = table(s.table());
        int n = s.assignments().size();
        int[] columns = new int[n];
        Object[] values = new Object[n];
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < n; i++) {
            Assignment a = s.assignments().get(i);
            if (!schema.hasColumn(a.column())) {
                throw new AnalysisException("no such column: " + a.column());
            }
            if (!seen.add(a.column())) {
                throw new AnalysisException("duplicate column: " + a.column());
            }
            int idx = schema.indexOf(a.column());
            checkValue(schema.columns().get(idx), a.value());
            columns[i] = idx;
            values[i] = a.value().value();
        }
        BoundExpr where = ExpressionBinder.bindPredicate(s.where(), schema);
        return new BoundUpdate(s.table(), columns, values, where);
    }

    private BoundStatement analyzeDelete(DeleteStmt s) {
        TableSchema schema = table(s.table());
        BoundExpr where = ExpressionBinder.bindPredicate(s.where(), schema);
        return new BoundDelete(s.table(), where);
    }

    /**
     * Redoslijed: (1) sve tablice (FROM pa JOIN-ovi) moraju postojati; (2) Scope nad svim
     * izvorima; (3) ON i-tog JOIN-a nad scope.prefix(i + 1) - kasniji izvori nisu vidljivi;
     * (4) projekcija nad punim scopeom; (5) WHERE nad punim scopeom.
     */
    private BoundStatement analyzeSelect(SelectStmt s) {
        // (1) tablice
        List<TableSchema> schemas = new ArrayList<>(1 + s.joins().size());
        List<String> qualifiers = new ArrayList<>(1 + s.joins().size());
        schemas.add(table(s.table()));
        qualifiers.add(s.alias() != null ? s.alias() : s.table());
        for (JoinClause j : s.joins()) {
            schemas.add(table(j.table()));
            qualifiers.add(j.alias() != null ? j.alias() : j.table());
        }

        // (2) scope
        Scope scope = new Scope(schemas, qualifiers);

        // (3) ON predikati
        List<BoundJoin> joins = new ArrayList<>(s.joins().size());
        for (int i = 1; i <= s.joins().size(); i++) {
            JoinClause j = s.joins().get(i - 1);
            BoundExpr on = ExpressionBinder.bindPredicate(j.on(), scope.prefix(i + 1));
            joins.add(new BoundJoin(j.table(), on));
        }

        // (4) projekcija
        int[] projection;
        List<String> names;
        if (s.selectAll()) {
            projection = new int[scope.width()];
            for (int i = 0; i < projection.length; i++) {
                projection[i] = i;
            }
            names = new ArrayList<>(projection.length);
            for (TableSchema schema : schemas) {
                names.addAll(schema.columnNames());
            }
        } else {
            projection = new int[s.columns().size()];
            names = new ArrayList<>(projection.length);
            for (int i = 0; i < projection.length; i++) {
                ColumnRef ref = s.columns().get(i);
                BoundColumn col = scope.resolve(ref);
                projection[i] = col.columnIndex();
                names.add(ref.name());
            }
        }

        // (5) WHERE
        BoundExpr where = ExpressionBinder.bindPredicate(s.where(), scope);
        return new BoundSelect(s.table(), joins, projection, names, where);
    }

    /** NULL u non-nullable stupac, zatim kompatibilnost tipa non-null literala. */
    private static void checkValue(Column c, Literal lit) {
        if (lit.type() == null) {
            if (!c.nullable()) {
                throw new AnalysisException("null value in non-nullable column: " + c.name());
            }
            return;
        }
        if (!Values.compatible(c.type(), lit.type())) {
            throw new AnalysisException("type mismatch: column " + c.name() + " is "
                    + c.type().name() + " but value is " + lit.type().name());
        }
    }
}
