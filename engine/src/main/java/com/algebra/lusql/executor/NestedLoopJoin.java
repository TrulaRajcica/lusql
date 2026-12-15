package com.algebra.lusql.executor;

import com.algebra.lusql.analyzer.BoundExpr;
import java.util.Objects;

/** Inner nested-loop join: za svaki lijevi red desno dijete se ponovno otvara; streama bez materijalizacije. */
public final class NestedLoopJoin implements Operator {

    private final Operator left;
    private final Operator right;
    private final BoundExpr on;
    private boolean open;
    private boolean rightOpen;
    private Object[] leftRow;

    public NestedLoopJoin(Operator left, Operator right, BoundExpr on) {
        this.left = Objects.requireNonNull(left, "left");
        this.right = Objects.requireNonNull(right, "right");
        this.on = on;
    }

    @Override
    public void open() {
        if (open) {
            close();
        }
        left.open();
        open = true;
        leftRow = null;
        rightOpen = false;
    }

    @Override
    public Object[] next() {
        if (!open) {
            throw new IllegalStateException("NestedLoopJoin is not open");
        }
        while (true) {
            if (leftRow == null) {
                leftRow = left.next();
                if (leftRow == null) {
                    return null;
                }
                right.open();
                rightOpen = true;
            }
            Object[] r;
            while ((r = right.next()) != null) {
                Object[] joined = new Object[leftRow.length + r.length];
                System.arraycopy(leftRow, 0, joined, 0, leftRow.length);
                System.arraycopy(r, 0, joined, leftRow.length, r.length);
                if (Evaluator.matches(on, joined)) {
                    return joined;
                }
            }
            right.close();
            rightOpen = false;
            leftRow = null;
        }
    }

    @Override
    public void close() {
        open = false;
        leftRow = null;
        try {
            if (rightOpen) {
                rightOpen = false;
                right.close();
            }
        } finally {
            left.close();
        }
    }

    @Override
    public String label() {
        return "NestedLoopJoin";
    }

    @Override
    public java.util.List<Operator> children() {
        return java.util.List.of(left, right);
    }
}
