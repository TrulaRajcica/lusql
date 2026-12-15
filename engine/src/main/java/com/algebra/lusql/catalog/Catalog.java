package com.algebra.lusql.catalog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Catalog: ime tablice -> shema, u redoslijedu stvaranja. */
public final class Catalog {

    private final Map<String, TableSchema> tables = new LinkedHashMap<>();
    /** Ime indeksa (globalno, case-sensitive) -> definicija, u redoslijedu stvaranja. */
    private final Map<String, IndexDef> indexes = new LinkedHashMap<>();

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
        // indeksi tablice nestaju s tablicom; imena se oslobađaju, indeksi drugih tablica ostaju
        indexes.values().removeIf(d -> d.table().equals(name));
        tables.remove(name);
    }

    /**
     * Registrira definiciju indeksa. Sve provjere prije upisa: neuspjeh ne mijenja catalog.
     */
    public void createIndex(IndexDef def) {
        Objects.requireNonNull(def);
        TableSchema schema = get(def.table()); // NO_SUCH_TABLE
        schema.indexOf(def.column()); // NO_SUCH_COLUMN
        if (indexes.containsKey(def.name())) {
            throw new CatalogException(CatalogException.Kind.INDEX_EXISTS,
                    "index already exists: " + def.name());
        }
        indexes.put(def.name(), def);
    }

    /** Nepromjenjiva lista definicija indeksa tablice u redoslijedu stvaranja. */
    public List<IndexDef> indexes(String table) {
        List<IndexDef> out = new ArrayList<>();
        for (IndexDef d : indexes.values()) {
            if (d.table().equals(table)) {
                out.add(d);
            }
        }
        return List.copyOf(out);
    }

    public IndexDef index(String name) {
        IndexDef def = indexes.get(name);
        if (def == null) {
            throw new CatalogException(CatalogException.Kind.NO_SUCH_INDEX,
                    "no such index: " + name);
        }
        return def;
    }

    public boolean indexExists(String name) {
        return indexes.containsKey(name);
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
