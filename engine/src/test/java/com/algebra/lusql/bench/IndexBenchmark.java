package com.algebra.lusql.bench;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.planner.Planner;
import com.algebra.lusql.storage.InMemoryStorage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Mikro-benchmark indeksa (zagrijavanje + medijan rundi) naspram prisilnog seq-scana. */
final class IndexBenchmark {

    private IndexBenchmark() {
    }

    record Report(int rows, int queries, long eqSeqNanos, long eqHashNanos, long rangeSeqNanos,
            long rangeTreeNanos, long checksum) {

        double eqSpeedup() {
            return (double) eqSeqNanos / eqHashNanos;
        }

        double rangeSpeedup() {
            return (double) rangeSeqNanos / rangeTreeNanos;
        }

        String format() {
            return String.format(Locale.ROOT,
                    "index benchmark: rows=%d queries=%d | eq: seq=%.3f ms, hash=%.3f ms, speedup=%.1fx"
                            + " | range: seq=%.3f ms, btree=%.3f ms, speedup=%.1fx",
                    rows, queries, eqSeqNanos / 1e6, eqHashNanos / 1e6, eqSpeedup(),
                    rangeSeqNanos / 1e6, rangeTreeNanos / 1e6, rangeSpeedup());
        }
    }

    static Report run(int rows, int queries, int warmupRounds, int measuredRounds, long seed) {
        Catalog catalog = new Catalog();
        IndexedStorage store = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        Analyzer analyzer = new Analyzer(catalog);
        Executor executor = new Executor(catalog, store);

        executor.execute(analyzer.analyze(Parser.parse("CREATE TABLE bench (id INTEGER, grp INTEGER, name TEXT)")));
        for (int i = 0; i < rows; i++) {
            store.insert("bench", new Object[] {(long) i, (long) (i % 1000), "n" + i});
        }
        executor.execute(analyzer.analyze(Parser.parse("CREATE INDEX idx_bench_id ON bench(id) USING HASH")));
        executor.execute(analyzer.analyze(Parser.parse("CREATE INDEX idx_bench_grp ON bench(grp) USING BTREE")));

        Random rnd = new Random(seed);
        List<BoundSelect> eq = new ArrayList<>();
        List<BoundSelect> range = new ArrayList<>();
        for (int q = 0; q < queries; q++) {
            int k = rnd.nextInt(rows);
            int g = k % 997;
            eq.add((BoundSelect) analyzer.analyze(Parser.parse("SELECT * FROM bench WHERE id = " + k)));
            range.add((BoundSelect) analyzer.analyze(
                    Parser.parse("SELECT * FROM bench WHERE grp BETWEEN " + g + " AND " + (g + 2))));
        }

        Planner indexPlanner = new Planner(catalog, store);
        Planner seqPlanner = new Planner(catalog, store, false);

        // ispravnost: isti multiset redova kroz oba puta
        for (List<BoundSelect> list : List.of(eq, range)) {
            for (BoundSelect b : list) {
                List<String> viaIndex = multiset(indexPlanner.plan(b));
                List<String> viaSeq = multiset(seqPlanner.plan(b));
                if (!viaIndex.equals(viaSeq)) {
                    throw new IllegalStateException("index and seq results differ for " + b);
                }
            }
        }

        long checksum = 0;
        for (int r = 0; r < warmupRounds; r++) {
            checksum += round(seqPlanner, eq) + round(indexPlanner, eq);
            checksum += round(seqPlanner, range) + round(indexPlanner, range);
        }

        long[] eqSeq = new long[measuredRounds];
        long[] eqIdx = new long[measuredRounds];
        long[] rgSeq = new long[measuredRounds];
        long[] rgIdx = new long[measuredRounds];
        for (int r = 0; r < measuredRounds; r++) {
            long t0 = System.nanoTime();
            checksum += round(seqPlanner, eq);
            long t1 = System.nanoTime();
            checksum += round(indexPlanner, eq);
            long t2 = System.nanoTime();
            checksum += round(seqPlanner, range);
            long t3 = System.nanoTime();
            checksum += round(indexPlanner, range);
            long t4 = System.nanoTime();
            eqSeq[r] = t1 - t0;
            eqIdx[r] = t2 - t1;
            rgSeq[r] = t3 - t2;
            rgIdx[r] = t4 - t3;
        }
        return new Report(rows, queries, median(eqSeq), median(eqIdx), median(rgSeq), median(rgIdx), checksum);
    }

    private static long round(Planner planner, List<BoundSelect> selects) {
        long count = 0;
        for (BoundSelect b : selects) {
            Operator op = planner.plan(b);
            op.open();
            try {
                while (op.next() != null) {
                    count++;
                }
            } finally {
                op.close();
            }
        }
        return count;
    }

    private static List<String> multiset(Operator op) {
        List<String> out = new ArrayList<>();
        op.open();
        try {
            Object[] row;
            while ((row = op.next()) != null) {
                out.add(Arrays.asList(row).toString());
            }
        } finally {
            op.close();
        }
        Collections.sort(out);
        return out;
    }

    private static long median(long[] xs) {
        long[] c = xs.clone();
        Arrays.sort(c);
        int n = c.length;
        return n % 2 == 1 ? c[n / 2] : (c[n / 2 - 1] + c[n / 2]) / 2;
    }
}
