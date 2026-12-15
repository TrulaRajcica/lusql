package com.algebra.lusql.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundSelect;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Operator;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.planner.Planner;
import com.algebra.lusql.storage.InMemoryStorage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class IndexBenchmarkTest {

    private static String lastLabel(Operator op) {
        Operator cur = op;
        while (!cur.children().isEmpty()) {
            cur = cur.children().get(0);
        }
        return cur.label();
    }

    @Test
    @Timeout(120)
    void indexBeatsSeqScan() throws Exception {
        IndexBenchmark.Report report = IndexBenchmark.run(20000, 200, 3, 5, 42L);
        String line = report.format();
        System.out.println(line);
        Path out = Path.of("build", "reports", "index-benchmark.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, line + System.lineSeparator(), StandardCharsets.UTF_8);

        assertEquals(20000, report.rows());
        assertTrue(report.checksum() > 0, line);
        assertTrue(report.eqSeqNanos() > 0 && report.eqHashNanos() > 0
                && report.rangeSeqNanos() > 0 && report.rangeTreeNanos() > 0, line);

        String written = Files.readString(out, StandardCharsets.UTF_8);
        assertTrue(written.startsWith("index benchmark: rows=20000 queries=200"), written);

        assertTrue(report.eqSpeedup() >= 5.0, "eq speedup too low: " + line);
        assertTrue(report.rangeSpeedup() >= 3.0, "range speedup too low: " + line);
    }

    @Test
    void planLabels() {
        Catalog catalog = new Catalog();
        IndexedStorage store = new IndexedStorage(catalog, new InMemoryStorage(catalog));
        Analyzer analyzer = new Analyzer(catalog);
        Executor executor = new Executor(catalog, store);
        for (String sql : List.of(
                "CREATE TABLE bench (id INTEGER, grp INTEGER, name TEXT)",
                "CREATE INDEX idx_bench_id ON bench(id) USING HASH",
                "CREATE INDEX idx_bench_grp ON bench(grp) USING BTREE")) {
            executor.execute(analyzer.analyze(Parser.parse(sql)));
        }
        Planner idx = new Planner(catalog, store);
        Planner seq = new Planner(catalog, store, false);
        BoundSelect eq = (BoundSelect) analyzer.analyze(Parser.parse("SELECT * FROM bench WHERE id = 1234"));
        BoundSelect rg = (BoundSelect) analyzer.analyze(
                Parser.parse("SELECT * FROM bench WHERE grp BETWEEN 10 AND 12"));
        assertEquals("IndexScan(bench, idx_bench_id, id = 1234)", lastLabel(idx.plan(eq)));
        assertEquals("SeqScan(bench)", lastLabel(seq.plan(eq)));
        assertEquals("IndexScan(bench, idx_bench_grp, grp >= 10 AND grp <= 12)", lastLabel(idx.plan(rg)));
    }
}
