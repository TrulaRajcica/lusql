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

    /**
     * Lijeva AND-kralježnica se obilazi petljom: najlijeviji ne-AND čvor je prvi konjunkt, zatim
     * se odozdo prema gore rastavlja desno dijete svakog AND čvora (rekurzivno; ta dubina je
     * ograničena parserom). Redoslijed konjunkata je slijeva nadesno.
     */
    private static void collect(BoundExpr e, List<BoundExpr> out) {
        if (e == null) {
            return;
        }
        List<BoundLogical> spine = new ArrayList<>();
        BoundExpr cur = e;
        while (cur instanceof BoundLogical l && l.op() == BinaryOp.AND) {
            spine.add(l);
            cur = l.left();
        }
        out.add(cur);
        for (int i = spine.size() - 1; i >= 0; i--) {
            collect(spine.get(i).right(), out);
        }
    }

    /** Skup tableIndex svih BoundColumn u izrazu; literal (i null) -> prazan skup. */
    public static Set<Integer> sources(BoundExpr e) {
        Set<Integer> out = new TreeSet<>();
        addSources(e, out);
        return out;
    }

    /** Lijeva kralježnica binarnih čvorova petljom; desna djeca i operandi rekurzivno. */
    private static void addSources(BoundExpr e, Set<Integer> out) {
        if (e == null) {
            return;
        }
        List<BoundExpr> rights = new ArrayList<>();
        BoundExpr cur = e;
        while (true) {
            if (cur instanceof BoundComparison c) {
                rights.add(c.right());
                cur = c.left();
            } else if (cur instanceof BoundLogical l) {
                rights.add(l.right());
                cur = l.left();
            } else {
                break;
            }
        }
        switch (cur) {
            case BoundColumn c -> out.add(c.tableIndex());
            case BoundLiteral l -> {
            }
            case BoundComparison c -> addSources(c, out);
            case BoundLogical l -> addSources(l, out);
            case BoundNot n -> addSources(n.operand(), out);
            case BoundIsNull n -> addSources(n.operand(), out);
        }
        for (int i = rights.size() - 1; i >= 0; i--) {
            addSources(rights.get(i), out);
        }
    }

    /**
     * Kopija izraza u kojoj je svaki BoundColumn(t, c, type) zamijenjen s
     * BoundColumn(t, columnMap[c], type); ostali čvorovi se rekonstruiraju. Lijeva kralježnica
     * binarnih čvorova se obnavlja petljom odozdo prema gore.
     */
    public static BoundExpr remap(BoundExpr e, int[] columnMap) {
        Objects.requireNonNull(columnMap, "columnMap");
        if (e == null) {
            return null;
        }
        List<BoundExpr> spine = new ArrayList<>();
        BoundExpr cur = e;
        while (cur instanceof BoundComparison || cur instanceof BoundLogical) {
            spine.add(cur);
            cur = cur instanceof BoundComparison c ? c.left() : ((BoundLogical) cur).left();
        }
        BoundExpr acc = remapLeaf(cur, columnMap);
        for (int i = spine.size() - 1; i >= 0; i--) {
            BoundExpr node = spine.get(i);
            if (node instanceof BoundComparison c) {
                acc = new BoundComparison(c.op(), acc, remap(c.right(), columnMap));
            } else {
                BoundLogical l = (BoundLogical) node;
                acc = new BoundLogical(l.op(), acc, remap(l.right(), columnMap));
            }
        }
        return acc;
    }

    /** Remap čvora koji nije BoundComparison/BoundLogical. */
    private static BoundExpr remapLeaf(BoundExpr e, int[] columnMap) {
        return switch (e) {
            case BoundColumn c -> new BoundColumn(c.tableIndex(), columnMap[c.columnIndex()], c.type());
            case BoundLiteral l -> l;
            case BoundComparison c -> remap(c, columnMap);
            case BoundLogical l -> remap(l, columnMap);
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
