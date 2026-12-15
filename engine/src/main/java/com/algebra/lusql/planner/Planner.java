package com.algebra.lusql.planner;

import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundJoin;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.executor.Filter;
import com.algebra.lusql.executor.NestedLoopJoin;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.executor.Project;
import com.algebra.lusql.executor.SeqScan;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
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

    public Planner(Catalog catalog, StorageEngine storage) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.storage = Objects.requireNonNull(storage, "storage");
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

    public Operator plan(BoundSelect s) {
        List<String> tables = s.tables();
        int n = tables.size();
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

        for (int pos = 1; pos < n; pos++) {
            int k = order[pos];
            placed.add(k);
            BoundExpr on = takeApplicable(conj, conjSources, used, placed, columnMap);
            op = new NestedLoopJoin(op, new SeqScan(storage, tables.get(k)), on);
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
        List<BoundExpr> take = new ArrayList<>();
        for (int i = 0; i < conj.size(); i++) {
            if (!used[i] && placed.containsAll(conjSources.get(i))) {
                used[i] = true;
                take.add(BoundExprs.remap(conj.get(i), columnMap));
            }
        }
        return BoundExprs.and(take);
    }
}
