package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogDropTest {

    private static TableSchema schema(String name, String col) {
        return new TableSchema(name, List.of(new Column(col, Type.INTEGER, false)));
    }

    @Test
    void dropRemovesSchema() {
        Catalog c = new Catalog();
        c.create(schema("t", "a"));
        c.drop("t");
        CatalogException e = assertThrows(CatalogException.class, () -> c.get("t"));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, e.kind());
        assertFalse(c.exists("t"));
        assertFalse(c.tableNames().contains("t"));
    }

    @Test
    void dropMissingLeavesStateUntouched() {
        Catalog c = new Catalog();
        TableSchema t = schema("t", "a");
        c.create(t);
        CatalogException e = assertThrows(CatalogException.class, () -> c.drop("nope"));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, e.kind());
        assertEquals("no such table: nope", e.getMessage());
        assertEquals(List.of("t"), c.tableNames());
        assertEquals(t, c.get("t"));
    }

    @Test
    void nameCanBeReusedAfterDrop() {
        Catalog c = new Catalog();
        c.create(schema("t", "a"));
        c.drop("t");
        TableSchema fresh = schema("t", "b");
        c.create(fresh);
        assertEquals(fresh, c.get("t"));
    }

    @Test
    void dropPreservesOrderOfRest() {
        Catalog c = new Catalog();
        c.create(schema("a", "x"));
        c.create(schema("b", "x"));
        c.create(schema("c", "x"));
        c.drop("b");
        assertEquals(List.of("a", "c"), c.tableNames());
    }

    @Test
    void secondDropFails() {
        Catalog c = new Catalog();
        c.create(schema("t", "a"));
        c.drop("t");
        CatalogException e = assertThrows(CatalogException.class, () -> c.drop("t"));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, e.kind());
    }
}
