package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class CatalogAlterMessageTest {

    private static TableSchema ab() {
        return new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, false),
                new Column("b", Type.TEXT, true)));
    }

    @Test
    void nonNullableMessageCarriesColumnName() {
        Catalog c = new Catalog();
        TableSchema orig = ab();
        c.create(orig);
        CatalogException e = assertThrows(CatalogException.class,
                () -> c.addColumn("t", new Column("c", Type.INTEGER, false)));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e.kind());
        assertEquals("invalid schema: added column c must be nullable", e.getMessage());
        assertEquals(orig, c.get("t"));
        assertEquals(List.of("t"), c.tableNames());
    }

    @Test
    void nonNullableMessageUsesActualName() {
        Catalog c = new Catalog();
        TableSchema orig = ab();
        c.create(orig);
        CatalogException e = assertThrows(CatalogException.class,
                () -> c.addColumn("t", new Column("zz", Type.TEXT, false)));
        assertEquals(CatalogException.Kind.INVALID_SCHEMA, e.kind());
        assertEquals("invalid schema: added column zz must be nullable", e.getMessage());
        assertEquals(orig, c.get("t"));
    }
}
