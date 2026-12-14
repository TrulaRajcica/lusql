package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogAlterTest {

    private static TableSchema ab() {
        return new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, false),
                new Column("b", Type.TEXT, true)));
    }

    private static Column nullable(String name) {
        return new Column(name, Type.BOOLEAN, true);
    }

    @Test
    void addColumnAppendsAtEnd() {
        Catalog c = new Catalog();
        c.create(ab());
        c.addColumn("t", nullable("c"));
        TableSchema s = c.get("t");
        assertEquals(3, s.arity());
        assertEquals(List.of("a", "b", "c"), s.columnNames());
        assertEquals(0, s.indexOf("a"));
        assertEquals(1, s.indexOf("b"));
        assertEquals(2, s.indexOf("c"));
    }

    @Test
    void earlierReferenceIsImmutable() {
        Catalog c = new Catalog();
        c.create(ab());
        TableSchema before = c.get("t");
        c.addColumn("t", nullable("c"));
        assertEquals(2, before.arity());
    }

    @Test
    void duplicateColumnLeavesCatalogUnchanged() {
        Catalog c = new Catalog();
        TableSchema orig = ab();
        c.create(orig);
        CatalogException e = assertThrows(CatalogException.class,
                () -> c.addColumn("t", nullable("a")));
        assertEquals(CatalogException.Kind.DUPLICATE_COLUMN, e.kind());
        assertEquals(orig, c.get("t"));
    }

    @Test
    void missingTable() {
        Catalog c = new Catalog();
        c.create(ab());
        CatalogException e = assertThrows(CatalogException.class,
                () -> c.addColumn("nope", nullable("c")));
        assertEquals(CatalogException.Kind.NO_SUCH_TABLE, e.kind());
        assertEquals(List.of("t"), c.tableNames());
    }

    @Test
    void nonNullableRejected() {
        Catalog c = new Catalog();
        TableSchema orig = ab();
        c.create(orig);
        CatalogException e = assertThrows(CatalogException.class,
                () -> c.addColumn("t", new Column("c", Type.INTEGER, false)));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e.kind());
        assertEquals(orig, c.get("t"));
    }

    @Test
    void twoConsecutiveAlters() {
        Catalog c = new Catalog();
        c.create(ab());
        c.addColumn("t", nullable("c"));
        c.addColumn("t", nullable("d"));
        assertEquals(List.of("a", "b", "c", "d"), c.get("t").columnNames());
    }

    @Test
    void tableOrderPreserved() {
        Catalog c = new Catalog();
        c.create(new TableSchema("x", List.of(new Column("k", Type.INTEGER, false))));
        c.create(new TableSchema("y", List.of(new Column("k", Type.INTEGER, false))));
        c.create(new TableSchema("z", List.of(new Column("k", Type.INTEGER, false))));
        c.addColumn("y", nullable("n"));
        assertEquals(List.of("x", "y", "z"), c.tableNames());
    }

    @Test
    void withColumnDirect() {
        TableSchema orig = ab();
        TableSchema ext = orig.withColumn(nullable("c"));
        assertEquals(2, orig.arity());
        assertEquals(List.of("a", "b", "c"), ext.columnNames());
        assertEquals("t", ext.name());
    }
}
