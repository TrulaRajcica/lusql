package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Column;
import java.util.Objects;

/** ALTER TABLE ... ADD COLUMN; stupac je provjereno nullable i novog imena. */
public record BoundAlterAddColumn(String table, Column column) implements BoundStatement {
    public BoundAlterAddColumn {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(column, "column");
    }
}
