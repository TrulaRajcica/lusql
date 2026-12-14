package com.algebra.lusql.catalog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Catalog: ime tablice -> shema, u redoslijedu stvaranja. */
public final class Catalog {

    private final Map<String, TableSchema> tables = new LinkedHashMap<>();

    public Catalog() {
    }

    public void create(TableSchema schema) {
        Objects.requireNonNull(schema);
        if (tables.containsKey(schema.name())) {
            throw new CatalogException(CatalogException.Kind.TABLE_EXISTS,
                    "table already exists: " + schema.name());
        }
        tables.put(schema.name(), schema);
    }

    public void drop(String name) {
        if (!tables.containsKey(name)) {
            throw new CatalogException(CatalogException.Kind.NO_SUCH_TABLE,
                    "no such table: " + name);
        }
        tables.remove(name);
    }

    public TableSchema addColumn(String table, Column column) {
        Objects.requireNonNull(column);
        TableSchema current = get(table); // NO_SUCH_TABLE
        if (!column.nullable()) {
            throw new CatalogException(CatalogException.Kind.INVALID_SCHEMA,
                    "invalid schema: added column " + column.name() + " must be nullable");
        }
        TableSchema updated = current.withColumn(column); // DUPLICATE_COLUMN
        tables.put(table, updated);
        return updated;
    }

    public TableSchema get(String name) {
        TableSchema schema = tables.get(name);
        if (schema == null) {
            throw new CatalogException(CatalogException.Kind.NO_SUCH_TABLE,
                    "no such table: " + name);
        }
        return schema;
    }

    public boolean exists(String name) {
        return tables.containsKey(name);
    }

    public List<TableSchema> tables() {
        return List.copyOf(tables.values());
    }

    public List<String> tableNames() {
        return List.copyOf(tables.keySet());
    }
}
