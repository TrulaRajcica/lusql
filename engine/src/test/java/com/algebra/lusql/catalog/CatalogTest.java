package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogTest {

    private static TableSchema schema(String name, String col) {
        return new TableSchema(name, List.of(new Column(col, Type.INTEGER, false)));
    }

    @Test
    void createThenGet() {
        Catalog c = new Catalog();
        TableSchema t = schema("t", "a");
        c.create(t);
        assertEquals(t, c.get("t"));
        assertTrue(c.exists("t"));
    }

    @Test
    void getMissing() {
        Catalog c = new Catalog();
        CatalogException e = assertThrows(CatalogException.class, () -> c.get("nope"));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, e.kind());
        assertEquals("no such table: nope", e.getMessage());
        assertFalse(c.exists("nope"));
    }

    @Test
    void duplicateCreateIsAtomic() {
        Catalog c = new Catalog();
        TableSchema original = schema("t", "a");
        c.create(original);
        int before = c.tables().size();
        CatalogException e = assertThrows(CatalogException.class, () -> c.create(schema("t", "b")));
        assertEquals(CatalogException.Kind.TABLE_EXISTS, e.kind());
        assertEquals("table already exists: t", e.getMessage());
        assertEquals(original, c.get("t"));
        assertEquals(before, c.tables().size());
    }

    @Test
    void creationOrderAndImmutability() {
        Catalog c = new Catalog();
        c.create(schema("z", "a"));
        c.create(schema("a", "a"));
        c.create(schema("m", "a"));
        assertEquals(List.of("z", "a", "m"), c.tableNames());
        assertEquals(3, c.tables().size());
        assertThrows(UnsupportedOperationException.class, () -> c.tableNames().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> c.tables().add(schema("x", "a")));
    }

    @Test
    void emptyCatalog() {
        Catalog c = new Catalog();
        assertTrue(c.tables().isEmpty());
        assertTrue(c.tableNames().isEmpty());
    }

    @Test
    void createNull() {
        Catalog c = new Catalog();
        assertThrows(NullPointerException.class, () -> c.create(null));
        assertTrue(c.tables().isEmpty());
    }
}
