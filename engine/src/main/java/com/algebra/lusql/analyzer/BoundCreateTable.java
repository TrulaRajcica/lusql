package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.TableSchema;
import java.util.Objects;

/** CREATE TABLE s već izgrađenom i provjerenom shemom. */
public record BoundCreateTable(TableSchema schema) implements BoundStatement {
    public BoundCreateTable {
        Objects.requireNonNull(schema, "schema");
    }
}
