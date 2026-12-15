package com.algebra.lusql.planner;

import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundIsNull;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.analyzer.BoundLogical;
import com.algebra.lusql.analyzer.BoundNot;
import com.algebra.lusql.parser.BinaryOp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Pomoćne operacije nad vezanim izrazima za planner (konjunkti, izvori, remapiranje stupaca). */
public final class BoundExprs {

    private BoundExprs() {
    }

    /**
     * Rastavlja izraz na konjunkte: null -> prazna lista; BoundLogical AND se rekurzivno
     * rastavlja slijeva nadesno; sve ostalo (i OR) je jedan konjunkt.
     */
    public static List<BoundExpr> conjuncts(BoundExpr e) {
        List<BoundExpr> out = new ArrayList<>();
        collect(e, out);
        return Collections.unmodifiableList(out);
    }

    private static void collect(BoundExpr e, List<BoundExpr> out) {
        if (e == null) {
            return;
        }
        if (e instanceof BoundLogical l && l.op() == BinaryOp.AND) {
            collect(l.left(), out);
            collect(l.right(), out);
            return;
        }
        out.add(e);
    }

    /** Skup tableIndex svih BoundColumn u izrazu; literal (i null) -> prazan skup. */
    public static Set<Integer> sources(BoundExpr e) {
        Set<Integer> out = new TreeSet<>();
        addSources(e, out);
        return out;
    }

    private static void addSources(BoundExpr e, Set<Integer> out) {
        if (e == null) {
            return;
        }
        switch (e) {
            case BoundColumn c -> out.add(c.tableIndex());
            case BoundLiteral l -> {
            }
            case BoundComparison c -> {
                addSources(c.left(), out);
                addSources(c.right(), out);
            }
            case BoundLogical l -> {
                addSources(l.left(), out);
                addSources(l.right(), out);
            }
            case BoundNot n -> addSources(n.operand(), out);
            case BoundIsNull n -> addSources(n.operand(), out);
        }
    }

    /**
     * Kopija izraza u kojoj je svaki BoundColumn(t, c, type) zamijenjen s
     * BoundColumn(t, columnMap[c], type); ostali čvorovi se rekonstruiraju.
     */
    public static BoundExpr remap(BoundExpr e, int[] columnMap) {
        Objects.requireNonNull(columnMap, "columnMap");
        if (e == null) {
            return null;
        }
        return switch (e) {
            case BoundColumn c -> new BoundColumn(c.tableIndex(), columnMap[c.columnIndex()], c.type());
            case BoundLiteral l -> l;
            case BoundComparison c -> new BoundComparison(c.op(), remap(c.left(), columnMap),
                    remap(c.right(), columnMap));
            case BoundLogical l -> new BoundLogical(l.op(), remap(l.left(), columnMap),
                    remap(l.right(), columnMap));
            case BoundNot n -> new BoundNot(remap(n.operand(), columnMap));
            case BoundIsNull n -> new BoundIsNull(remap(n.operand(), columnMap), n.negated());
        };
    }

    /** Prazna -> null, jedan -> taj, inače lijevo-asocijativni BoundLogical(AND, ...). */
    public static BoundExpr and(List<BoundExpr> es) {
        Objects.requireNonNull(es, "es");
        BoundExpr acc = null;
        for (BoundExpr e : es) {
            acc = acc == null ? e : new BoundLogical(BinaryOp.AND, acc, e);
        }
        return acc;
    }
}
