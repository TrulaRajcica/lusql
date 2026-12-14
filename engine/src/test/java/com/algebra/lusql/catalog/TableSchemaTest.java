package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TableSchemaTest {

    private static TableSchema ab() {
        return new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, false),
                new Column("b", Type.TEXT, true)));
    }

    @Test
    void positionsAndNames() {
        TableSchema s = ab();
        assertEquals(2, s.arity());
        assertEquals(0, s.indexOf("a"));
        assertEquals(1, s.indexOf("b"));
        assertEquals(List.of("a", "b"), s.columnNames());
        assertEquals(Type.TEXT, s.column("b").type());
    }

    @Test
    void unknownColumn() {
        CatalogException e = assertThrows(CatalogException.class, () -> ab().indexOf("x"));
        assertEquals(CatalogException.Kind.NO_SUCH_COLUMN, e.kind());
        assertEquals("no such column: x", e.getMessage());
        assertThrows(CatalogException.class, () -> ab().column("x"));
    }

    @Test
    void duplicateColumn() {
        CatalogException e = assertThrows(CatalogException.class, () -> new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, false),
                new Column("a", Type.TEXT, true))));
        assertEquals(CatalogException.Kind.DUPLICATE_COLUMN, e.kind());
        assertEquals("duplicate column: a", e.getMessage());
    }

    @Test
    void invalidSchema() {
        CatalogException e1 = assertThrows(CatalogException.class,
                () -> new TableSchema("t", List.of()));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e1.kind());
        List<Column> cols = List.of(new Column("a", Type.INTEGER, false));
        CatalogException e2 = assertThrows(CatalogException.class, () -> new TableSchema("", cols));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e2.kind());
        CatalogException e3 = assertThrows(CatalogException.class, () -> new TableSchema("  ", cols));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e3.kind());
    }

    @Test
    void immutable() {
        List<Column> src = new ArrayList<>();
        src.add(new Column("a", Type.INTEGER, false));
        TableSchema s = new TableSchema("t", src);
        src.add(new Column("b", Type.TEXT, true));
        assertEquals(1, s.arity());
        assertThrows(UnsupportedOperationException.class,
                () -> s.columns().add(new Column("c", Type.TEXT, true)));
    }

    @Test
    void columnValidation() {
        assertThrows(IllegalArgumentException.class, () -> new Column(" ", Type.TEXT, true));
        assertThrows(NullPointerException.class, () -> new Column("a", null, true));
    }

    @Test
    void caseSensitive() {
        TableSchema s = ab();
        assertFalse(s.hasColumn("A"));
        assertTrue(s.hasColumn("a"));
    }

    @Test
    void equalSchemas() {
        assertEquals(ab(), ab());
    }
}
