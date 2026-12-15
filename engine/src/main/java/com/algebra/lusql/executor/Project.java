package com.algebra.lusql.executor;

import java.util.Objects;

/** Vraća nove nizove s odabranim stupcima u zadanom redoslijedu. */
public final class Project implements Operator {

    private final Operator child;
    private final int[] columns;
    private boolean open;

    public Project(Operator child, int[] columns) {
        this.child = Objects.requireNonNull(child, "child");
        this.columns = Objects.requireNonNull(columns, "columns").clone();
    }

    @Override
    public void open() {
        child.open();
        open = true;
    }

    @Override
    public Object[] next() {
        if (!open) {
            throw new IllegalStateException("Project is not open");
        }
        Object[] row = child.next();
        if (row == null) {
            return null;
        }
        Object[] out = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            out[i] = row[columns[i]];
        }
        return out;
    }

    @Override
    public void close() {
        open = false;
        child.close();
    }

    @Override
    public String label() {
        return "Project";
    }

    @Override
    public java.util.List<Operator> children() {
        return java.util.List.of(child);
    }
}
