package com.algebra.lusql.analyzer;

import java.util.Objects;

/**
 * DROP TABLE. exists == false moguće je samo uz IF EXISTS; executor tada ne radi ništa.
 */
public record BoundDropTable(String table, boolean exists) implements BoundStatement {
    public BoundDropTable {
        Objects.requireNonNull(table, "table");
    }
}
