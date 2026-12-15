package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.StatementSplitter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Provjerava da engine/docs/PERSISTENCE.md odgovara kodu. Radni direktorij testa je engine/. */
class PersistenceDocTest {

    private static final Path DOC = Path.of("docs/PERSISTENCE.md");

    private static final List<String> HEADINGS = List.of(
            "## Raspored na disku", "## Catalog prvi", "## Stranice i RID-ovi", "## Buffer pool",
            "## Redoslijed pokretanja", "## Trajnost i kill", "## Testovi i upotreba",
            "## Izvan opsega");

    private static final List<String> WORDS = List.of(
            "catalog.tmp", "ATOMIC_MOVE", "TOMBSTONE", "LRU", "write-through", "corrupt catalog file",
            "row too large", ".stats", "--data", "PersistentLoadStrategyTest", "KillAndReloadTest",
            "-Xmx256m");

    @TempDir
    Path tempDir;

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
    void sqlBlockRunsOnPersistentEngineAndSurvivesReopen() throws IOException {
        List<String> blocks = sqlBlocks(doc());
        assertFalse(blocks.isEmpty(), "nema ```sql blokova");
        String script = String.join("\n", blocks);

        List<String> selects = StatementSplitter.split(script).stream()
                .filter(s -> s.startsWith("SELECT"))
                .toList();
        assertEquals(1, selects.size(), "očekujem točno jedan SELECT u primjeru");
        String select = selects.get(0);

        String before;
        try (Engine e = Engine.open(tempDir, 4)) {
            String out = ScriptRunner.runScript(e, script);
            for (String line : out.lines().toList()) {
                assertFalse(line.startsWith("error: "), "greška u primjeru: " + line + "\n" + out);
            }
            assertTrue(out.contains("IndexScan("), out);
            before = e.execute(select).render();
        }

        try (Engine e = Engine.open(tempDir, 4)) {
            assertFalse(e.tableNames().isEmpty(), "tablice nakon ponovnog otvaranja");
            assertEquals(before, e.execute(select).render());
        }
    }
}
