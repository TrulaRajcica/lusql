package com.algebra.lusql.planner;

import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundJoin;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.executor.Filter;
import com.algebra.lusql.executor.IndexLookup;
import com.algebra.lusql.executor.IndexNestedLoopJoin;
import com.algebra.lusql.executor.IndexScan;
import com.algebra.lusql.executor.NestedLoopJoin;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.executor.Project;
import com.algebra.lusql.executor.SeqScan;
import com.algebra.lusql.index.Index;
import com.algebra.lusql.index.IndexCondition;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Gradi stablo operatora za SELECT. Za više izvora bira redoslijed jednostavnom determinističkom
 * heuristikom (veća tablica vani, manja unutra, bez nepotrebnih kartezijevih produkata), ON
 * predikate rastavlja na konjunkte i primjenjuje svaki čim su sve njegove tablice spojene, a
 * rezultat prije WHERE-a vraća u kanonski raspored stupaca (FROM redoslijed).
 */
public final class Planner {

    private final Catalog catalog;
    private final StorageEngine storage;
    private final boolean useIndexes;

    public Planner(Catalog catalog, StorageEngine storage) {
        this(catalog, storage, true);
    }

    /** useIndexes == false: uvijek SeqScan (npr. za usporedbu s indeksnim planom). */
    public Planner(Catalog catalog, StorageEngine storage, boolean useIndexes) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.useIndexes = useIndexes;
    }

    /** Indeksi izvora (0 = FROM, i = i-ti JOIN) u fizičkom redoslijedu, najvanjskiji prvi. */
    public int[] joinOrder(BoundSelect s) {
        List<String> tables = s.tables();
        int n = tables.size();
        if (n == 1) {
            return new int[] {0};
        }
        long[] count = new long[n];
        for (int i = 0; i < n; i++) {
            count[i] = countLive(tables.get(i));
        }
        List<Set<Integer>> conjSources = new ArrayList<>();
        for (BoundExpr c : onConjuncts(s)) {
            conjSources.add(BoundExprs.sources(c));
        }

        int[] order = new int[n];
        boolean[] placedFlag = new boolean[n];
        Set<Integer> placed = new HashSet<>();

        int first = 0;
        for (int i = 1; i < n; i++) {
            if (count[i] > count[first]) {
                first = i;
            }
        }
        order[0] = first;
        placedFlag[first] = true;
        placed.add(first);

        for (int pos = 1; pos < n; pos++) {
            int bestConnected = -1;
            int bestAny = -1;
            for (int r = 0; r < n; r++) {
                if (placedFlag[r]) {
                    continue;
                }
                if (bestAny < 0 || count[r] > count[bestAny]) {
                    bestAny = r;
                }
                if (connected(r, placed, conjSources)
                        && (bestConnected < 0 || count[r] > count[bestConnected])) {
                    bestConnected = r;
                }
            }
            int pick = bestConnected >= 0 ? bestConnected : bestAny;
            order[pos] = pick;
            placedFlag[pick] = true;
            placed.add(pick);
        }
        return order;
    }

    /** r je povezan ako neki konjunkt sadrži r i barem jedan postavljeni izvor, a sve mu je u postavljenima ∪ {r}. */
    private static boolean connected(int r, Set<Integer> placed, List<Set<Integer>> conjSources) {
        for (Set<Integer> src : conjSources) {
            if (!src.contains(r)) {
                continue;
            }
            boolean touchesPlaced = false;
            boolean subset = true;
            for (Integer t : src) {
                if (placed.contains(t)) {
                    touchesPlaced = true;
                } else if (!t.equals(r)) {
                    subset = false;
                    break;
                }
            }
            if (touchesPlaced && subset) {
                return true;
            }
        }
        return false;
    }

    private long countLive(String table) {
        long c = 0;
        Iterator<?> it = storage.scan(table);
        while (it.hasNext()) {
            it.next();
            c++;
        }
        return c;
    }

    private static List<BoundExpr> onConjuncts(BoundSelect s) {
        List<BoundExpr> out = new ArrayList<>();
        for (BoundJoin j : s.joins()) {
            out.addAll(BoundExprs.conjuncts(j.on()));
        }
        return out;
    }

    public String explain(BoundSelect s) {
        return PlanPrinter.render(plan(s));
    }

    public Operator plan(BoundSelect s) {
        List<String> tables = s.tables();
        int n = tables.size();
        if (n == 1 && useIndexes && storage instanceof IndexedStorage indexed && s.where() != null) {
            Operator viaIndex = planIndexed(s, indexed);
            if (viaIndex != null) {
                return new Project(viaIndex, s.projection());
            }
        }
        Operator op;
        if (n == 1) {
            op = new SeqScan(storage, s.table());
        } else {
            op = planJoins(s, tables);
        }
        if (s.where() != null) {
            op = new Filter(op, s.where());
        }
        return new Project(op, s.projection());
    }

    /** Konjunkt oblika stupac op ne-NULL-literal, normaliziran tako da je stupac lijevo. */
    private record Sarg(int position, int column, BinaryOp op, Object value) {
    }

    /** Dostupni indeks tablice s pozicijom stupca po trenutnoj shemi. */
    private record Available(IndexDef def, Index index, int column) {
    }

    /**
     * IndexScan (+ Filter za rezidual) za SELECT nad jednom tablicom, ili null ako nijedan
     * konjunkt nema prikladan indeks. Pravilo: prvi EQ s HASH, pa prvi EQ s BTREE, pa prvi
     * raspon s BTREE (donja = prvi GT/GE, gornja = prvi LT/LE na tom stupcu). HASH nikad za raspon.
     */
    private Operator planIndexed(BoundSelect s, IndexedStorage indexed) {
        String table = s.table();
        TableSchema schema = catalog.get(table);
        List<Available> available = new ArrayList<>();
        for (IndexDef def : catalog.indexes(table)) {
            Optional<Index> idx = indexed.index(def.name());
            if (idx.isPresent() && schema.hasColumn(def.column())) {
                available.add(new Available(def, idx.get(), schema.indexOf(def.column())));
            }
        }
        if (available.isEmpty()) {
            return null;
        }

        List<BoundExpr> conj = BoundExprs.conjuncts(s.where());
        List<Sarg> sargs = new ArrayList<>();
        for (int i = 0; i < conj.size(); i++) {
            Sarg sarg = sarg(i, conj.get(i));
            if (sarg != null) {
                sargs.add(sarg);
            }
        }

        Available chosen = null;
        IndexCondition condition = null;
        Set<Integer> used = new HashSet<>();

        // 1) i 2): jednakost, HASH ima prednost pred BTREE
        for (IndexKind kind : new IndexKind[] {IndexKind.HASH, IndexKind.BTREE}) {
            for (Sarg sarg : sargs) {
                if (sarg.op() != BinaryOp.EQ) {
                    continue;
                }
                Available a = first(available, sarg.column(), kind);
                if (a != null) {
                    chosen = a;
                    condition = IndexCondition.equalTo(sarg.value());
                    used.add(sarg.position());
                    break;
                }
            }
            if (chosen != null) {
                break;
            }
        }

        // 3): raspon preko BTREE
        if (chosen == null) {
            for (Sarg sarg : sargs) {
                if (sarg.op() == BinaryOp.EQ) {
                    continue;
                }
                Available a = first(available, sarg.column(), IndexKind.BTREE);
                if (a == null) {
                    continue;
                }
                Sarg lower = null;
                Sarg upper = null;
                for (Sarg other : sargs) {
                    if (other.column() != sarg.column()) {
                        continue;
                    }
                    if (lower == null && (other.op() == BinaryOp.GT || other.op() == BinaryOp.GE)) {
                        lower = other;
                    } else if (upper == null && (other.op() == BinaryOp.LT || other.op() == BinaryOp.LE)) {
                        upper = other;
                    }
                }
                chosen = a;
                condition = IndexCondition.range(
                        lower == null ? null : lower.value(), lower != null && lower.op() == BinaryOp.GE,
                        upper == null ? null : upper.value(), upper != null && upper.op() == BinaryOp.LE);
                if (lower != null) {
                    used.add(lower.position());
                }
                if (upper != null) {
                    used.add(upper.position());
                }
                break;
            }
        }

        if (chosen == null) {
            return null;
        }
        Operator op = new IndexScan(storage, chosen.def(), chosen.index(), chosen.column(), condition);
        List<BoundExpr> residual = new ArrayList<>();
        for (int i = 0; i < conj.size(); i++) {
            if (!used.contains(i)) {
                residual.add(conj.get(i));
            }
        }
        if (!residual.isEmpty()) {
            op = new Filter(op, BoundExprs.and(residual));
        }
        return op;
    }

    private static Available first(List<Available> available, int column, IndexKind kind) {
        for (Available a : available) {
            if (a.column() == column && a.def().kind() == kind) {
                return a;
            }
        }
        return null;
    }

    /**
     * Prikladan konjunkt: usporedba EQ/LT/LE/GT/GE između stupca i ne-NULL literala. Literal
     * lijevo -> op se zrcali. NE, NULL literal, OR, NOT, IS [NOT] NULL i stupac-stupac -> null.
     */
    private static Sarg sarg(int position, BoundExpr e) {
        if (!(e instanceof BoundComparison c)) {
            return null;
        }
        BinaryOp op = c.op();
        if (op != BinaryOp.EQ && op != BinaryOp.LT && op != BinaryOp.LE
                && op != BinaryOp.GT && op != BinaryOp.GE) {
            return null;
        }
        if (c.left() instanceof BoundColumn col && c.right() instanceof BoundLiteral lit) {
            return lit.value() == null ? null : new Sarg(position, col.columnIndex(), op, lit.value());
        }
        if (c.left() instanceof BoundLiteral lit && c.right() instanceof BoundColumn col) {
            return lit.value() == null ? null : new Sarg(position, col.columnIndex(), mirror(op), lit.value());
        }
        return null;
    }

    private static BinaryOp mirror(BinaryOp op) {
        return switch (op) {
            case LT -> BinaryOp.GT;
            case GT -> BinaryOp.LT;
            case LE -> BinaryOp.GE;
            case GE -> BinaryOp.LE;
            default -> op;
        };
    }

    /** Stablo joinova koje na izlazu daje redove u KANONSKOM rasporedu stupaca. */
    private Operator planJoins(BoundSelect s, List<String> tables) {
        int n = tables.size();
        int[] width = new int[n];
        int[] canonOffset = new int[n];
        int total = 0;
        for (int i = 0; i < n; i++) {
            width[i] = catalog.get(tables.get(i)).arity();
            canonOffset[i] = total;
            total += width[i];
        }

        int[] order = joinOrder(s);
        int[] columnMap = new int[total];
        int phys = 0;
        for (int src : order) {
            for (int c = 0; c < width[src]; c++) {
                columnMap[canonOffset[src] + c] = phys + c;
            }
            phys += width[src];
        }

        List<BoundExpr> conj = onConjuncts(s);
        List<Set<Integer>> conjSources = new ArrayList<>(conj.size());
        for (BoundExpr c : conj) {
            conjSources.add(BoundExprs.sources(c));
        }
        boolean[] used = new boolean[conj.size()];
        Set<Integer> placed = new HashSet<>();

        int first = order[0];
        placed.add(first);
        Operator op = new SeqScan(storage, tables.get(first));
        BoundExpr firstPred = takeApplicable(conj, conjSources, used, placed, columnMap);
        if (firstPred != null) {
            op = new Filter(op, firstPred);
        }

        IndexedStorage indexed = useIndexes && storage instanceof IndexedStorage is ? is : null;
        for (int pos = 1; pos < n; pos++) {
            int k = order[pos];
            Set<Integer> before = new HashSet<>(placed);
            placed.add(k);
            List<BoundExpr> raw = new ArrayList<>();
            BoundExpr on = takeApplicable(conj, conjSources, used, placed, columnMap, raw);
            JoinLookup lookup = indexed == null ? null
                    : joinLookup(raw, k, before, tables.get(k), canonOffset[k], indexed);
            if (lookup != null) {
                int leftKey = columnMap[lookup.outerCanonical()];
                op = new IndexNestedLoopJoin(op, new IndexLookup(storage, lookup.available().def(),
                        lookup.available().index(), lookup.available().column()), leftKey, on);
            } else {
                op = new NestedLoopJoin(op, new SeqScan(storage, tables.get(k)), on);
            }
        }

        for (boolean u : used) {
            if (!u) {
                throw new IllegalStateException("join conjunct not placed");
            }
        }
        // izlaz[j] = fizički[columnMap[j]] -> kanonski raspored
        return new Project(op, columnMap);
    }

    /** Uzima (i označava iskorištenima) sve neiskorištene konjunkte čiji su izvori podskup postavljenih. */
    private static BoundExpr takeApplicable(List<BoundExpr> conj, List<Set<Integer>> conjSources,
            boolean[] used, Set<Integer> placed, int[] columnMap) {
        return takeApplicable(conj, conjSources, used, placed, columnMap, new ArrayList<>());
    }

    /** Kao gore; uz to u raw dodaje uzete konjunkte prije remapa (istim redom). */
    private static BoundExpr takeApplicable(List<BoundExpr> conj, List<Set<Integer>> conjSources,
            boolean[] used, Set<Integer> placed, int[] columnMap, List<BoundExpr> raw) {
        List<BoundExpr> take = new ArrayList<>();
        for (int i = 0; i < conj.size(); i++) {
            if (!used[i] && placed.containsAll(conjSources.get(i))) {
                used[i] = true;
                raw.add(conj.get(i));
                take.add(BoundExprs.remap(conj.get(i), columnMap));
            }
        }
        return BoundExprs.and(take);
    }

    /** Indeks za lookup na unutarnjoj strani i kanonski indeks stupca vanjske strane jednakosti. */
    private record JoinLookup(Available available, int outerCanonical) {
    }

    /**
     * Prvi konjunkt oblika k.col = p.col (p već postavljen, p != k) određuje stupac izvora k; za
     * njega se traži indeks (prvo HASH, zatim BTREE, unutar vrste po redoslijedu stvaranja).
     * Literal, OR, NE i ostali oblici nikad ne pokreću lookup. Nema prikladnog -> null.
     */
    private JoinLookup joinLookup(List<BoundExpr> raw, int k, Set<Integer> before, String table,
            int offset, IndexedStorage indexed) {
        BoundColumn inner = null;
        BoundColumn outer = null;
        for (BoundExpr e : raw) {
            if (!(e instanceof BoundComparison c) || c.op() != BinaryOp.EQ) {
                continue;
            }
            if (!(c.left() instanceof BoundColumn l) || !(c.right() instanceof BoundColumn r)) {
                continue;
            }
            if (l.tableIndex() == k && r.tableIndex() != k && before.contains(r.tableIndex())) {
                inner = l;
                outer = r;
                break;
            }
            if (r.tableIndex() == k && l.tableIndex() != k && before.contains(l.tableIndex())) {
                inner = r;
                outer = l;
                break;
            }
        }
        if (inner == null) {
            return null;
        }
        int column = inner.columnIndex() - offset;
        TableSchema schema = catalog.get(table);
        List<Available> available = new ArrayList<>();
        for (IndexDef def : catalog.indexes(table)) {
            Optional<Index> idx = indexed.index(def.name());
            if (idx.isPresent() && schema.hasColumn(def.column())) {
                available.add(new Available(def, idx.get(), schema.indexOf(def.column())));
            }
        }
        for (IndexKind kind : new IndexKind[] {IndexKind.HASH, IndexKind.BTREE}) {
            Available a = first(available, column, kind);
            if (a != null) {
                return new JoinLookup(a, outer.columnIndex());
            }
        }
        return null;
    }
}
