package com.algebra.lusql.executor;

import com.algebra.lusql.analyzer.BoundExpr;
import java.util.Objects;

/** Propušta samo redove za koje je predikat točno TRUE. */
public final class Filter implements Operator {

    private final Operator child;
    private final BoundExpr predicate;
    private boolean open;

    public Filter(Operator child, BoundExpr predicate) {
        this.child = Objects.requireNonNull(child, "child");
        this.predicate = predicate;
    }

    @Override
    public void open() {
        child.open();
        open = true;
    }

    @Override
    public Object[] next() {
        if (!open) {
            throw new IllegalStateException("Filter is not open");
        }
        Object[] row;
        while ((row = child.next()) != null) {
            if (Evaluator.matches(predicate, row)) {
                return row;
            }
        }
        return null;
    }

    @Override
    public void close() {
        open = false;
        child.close();
    }

    @Override
    public String label() {
        return "Filter";
    }

    @Override
    public java.util.List<Operator> children() {
        return java.util.List.of(child);
    }
}
