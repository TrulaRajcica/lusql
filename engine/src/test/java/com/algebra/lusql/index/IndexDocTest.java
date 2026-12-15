package com.algebra.lusql.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Provjerava da engine/docs/INDEXES.md odgovara kodu. Radni direktorij testa je engine/. */
class IndexDocTest {

    private static final Path DOC = Path.of("docs/INDEXES.md");

    private static final List<String> HEADINGS = List.of(
            "## Strukture", "## Sintaksa", "## NULL", "## Sinkronizacija",
            "## Odabir indeksa", "## Plan", "## Benchmark", "## Izvan opsega");

    private static final List<String> WORDS = List.of(
            "USING HASH", "USING BTREE", "BETWEEN", "SeqScan", "IndexScan", "IndexLookup", ".plan",
            "stale index entry", "DROP TABLE", "ALTER TABLE", "build/reports/index-benchmark.txt");

    private static String doc() throws IOException {
        return Files.readString(DOC, StandardCharsets.UTF_8);
    }

    /**
     * Vraća tekst svakog bloka koji počinje točno linijom "```sql"; blok završava sljedećom linijom
     * "```". Ostali fenced blokovi se ignoriraju.
     */
    private static List<String> sqlBlocks(String doc) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = null;
        for (String line : doc.split("\\R", -1)) {
            String s = line.strip();
            if (cur == null) {
                if (s.equals("```sql")) {
                    cur = new StringBuilder();
                }
            } else if (s.equals("```")) {
                out.add(cur.toString());
                cur = null;
            } else {
                cur.append(line).append('\n');
            }
        }
        assertNull(cur, "nezatvoren ```sql blok");
        return out;
    }

    @Test
    void documentFileExistsWithAllEightHeadings() throws IOException {
        assertTrue(Files.isRegularFile(DOC), "nedostaje " + DOC.toAbsolutePath());
        List<String> lines = doc().lines().map(String::strip).toList();
        for (String heading : HEADINGS) {
            assertTrue(lines.contains(heading), "nedostaje naslov: " + heading);
        }
    }

    @Test
    void documentContainsRequiredTerms() throws IOException {
        String d = doc();
        for (String w : WORDS) {
            assertTrue(d.contains(w), "nedostaje: " + w);
        }
    }

    @Test
    void sqlBlockRunsOnFreshEngineWithoutErrors() throws IOException {
        List<String> blocks = sqlBlocks(doc());
        assertFalse(blocks.isEmpty(), "nema ```sql blokova");
        String script = String.join("\n", blocks);

        for (String needle : List.of("CREATE TABLE", "INSERT INTO", "CREATE INDEX", "USING HASH",
                "USING BTREE")) {
            assertTrue(script.contains(needle), "blok nema: " + needle);
        }
        long plans = script.lines().filter(l -> l.strip().startsWith(".plan")).count();
        assertTrue(plans >= 3, "premalo .plan redaka: " + plans);

        String out = ScriptRunner.runScript(new Engine(), script);
        List<String> outLines = out.lines().toList();
        for (String line : outLines) {
            assertFalse(line.startsWith("error: "), "greška u primjeru: " + line + "\n" + out);
        }
        assertTrue(out.contains("IndexScan("), out);
        assertTrue(out.contains("SeqScan("), out);
    }
}
