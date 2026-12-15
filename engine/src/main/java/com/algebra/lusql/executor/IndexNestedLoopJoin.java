package com.algebra.lusql.executor;

import com.algebra.lusql.analyzer.BoundExpr;
import java.util.List;
import java.util.Objects;

/**
 * Inner join s indeksnim lookupom na unutarnjoj strani: za svaki lijevi red ključ left[leftKey]
 * se veže u IndexLookup i desna strana se ponovno otvara. NULL ključ nikad ne spaja. Spojeni red
 * je left ++ right (kao NestedLoopJoin) i vraća se samo ako cijeli ON (uključujući jednakost)
 * daje točno TRUE. Lijeva strana se streama, ne materijalizira.
 */
public final class IndexNestedLoopJoin implements Operator {

    private final Operator left;
    private final IndexLookup right;
    private final int leftKey;
    private final BoundExpr on;
    private boolean open;
    private boolean rightOpen;
    private Object[] leftRow;

    public IndexNestedLoopJoin(Operator left, IndexLookup right, int leftKey, BoundExpr on) {
        this.left = Objects.requireNonNull(left, "left");
        this.right = Objects.requireNonNull(right, "right");
        if (leftKey < 0) {
            throw new IllegalArgumentException("leftKey must be >= 0: " + leftKey);
        }
        this.leftKey = leftKey;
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
            throw new IllegalStateException("IndexNestedLoopJoin is not open");
        }
        while (true) {
            if (leftRow == null) {
                Object[] l = left.next();
                if (l == null) {
                    return null;
                }
                Object key = l[leftKey];
                if (key == null) {
                    continue; // NULL nikad ne spaja
                }
                leftRow = l;
                right.bind(key);
                if (rightOpen) {
                    rightOpen = false;
                    right.close();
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
        return "IndexNestedLoopJoin";
    }

    @Override
    public List<Operator> children() {
        return List.of(left, right);
    }
}
