package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Provjerava da engine/README.md i engine/docs/GRAMMAR.md (odjeljak o meta-naredbama i dubini izraza)
 * odgovaraju stvarnom stanju repozitorija. Radni direktorij testa je engine/.
 */
class ReadmeDocTest {

    private static final Path README = Path.of("README.md");
    private static final Path GRAMMAR = Path.of("docs/GRAMMAR.md");

    private static final List<String> HEADINGS = List.of(
            "## Zahtjevi", "## Izgradnja i testovi", "## Pokretanje", "## Razine",
            "## Demo", "## Izbor jezika", "## Dokumentacija", "## Ograničenja");

    private static final List<String> DEMO_FILES = List.of(
            "1_pass.sql", "2_join.sql", "3_index.sql", "4_persist_write.sql", "5_persist_read.sql");

    private static final List<String> REQUIRED_LINKS = List.of(
            "../docs/odluke/001-arhitektura-harnessa.md", "docs/GRAMMAR.md", "docs/INDEXES.md",
            "docs/PERSISTENCE.md", "docs/ERRORS.md", "demo/run_demo.sh");

    private static final List<String> META_COMMANDS = List.of(
            ".help", ".tables", ".schema", ".plan", ".stats", ".exit");

    private static final Pattern LINK = Pattern.compile("\\]\\(([^)\\s]+)\\)");

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /** Linije između naslova {@code heading} i sljedećeg naslova druge ili iste razine "## ". */
    private static List<String> section(String doc, String heading) {
        List<String> out = new ArrayList<>();
        boolean inside = false;
        for (String line : doc.split("\\R", -1)) {
            String s = line.strip();
            if (!inside) {
                inside = s.equals(heading);
            } else if (s.startsWith("## ")) {
                break;
            } else {
                out.add(line);
            }
        }
        assertTrue(inside, "nedostaje odjeljak: " + heading);
        return out;
    }

    /** Linije unutar fenced blokova koji počinju točno oznakom "```sql". */
    private static List<String> sqlBlockLines(String doc) {
        List<String> out = new ArrayList<>();
        boolean inside = false;
        for (String line : doc.split("\\R", -1)) {
            String s = line.strip();
            if (!inside) {
                inside = s.equals("```sql");
            } else if (s.equals("```")) {
                inside = false;
            } else {
                out.add(line);
            }
        }
        assertFalse(inside, "nezatvoren ```sql blok");
        return out;
    }

    @Test
    void readmeHasAllEightHeadings() throws IOException {
        List<String> lines = read(README).lines().map(String::strip).toList();
        for (String heading : HEADINGS) {
            assertTrue(lines.contains(heading), "nedostaje naslov: " + heading);
        }
    }

    @Test
    void everyRelativeLinkExistsOnDisk() throws IOException {
        String doc = read(README);
        Set<String> targets = new TreeSet<>();
        Matcher m = LINK.matcher(doc);
        while (m.find()) {
            String target = m.group(1);
            if (target.startsWith("http://") || target.startsWith("https://")
                    || target.startsWith("mailto:") || target.startsWith("#")) {
                continue;
            }
            String path = target.contains("#") ? target.substring(0, target.indexOf('#')) : target;
            targets.add(path);
            assertTrue(Files.exists(Path.of(path)), "poveznica ne postoji: " + target);
        }
        for (String required : REQUIRED_LINKS) {
            assertTrue(targets.contains(required), "nedostaje poveznica: " + required);
        }
    }

    @Test
    void readmeMentionsDataInstallDistJava21AndAllDemoFiles() throws IOException {
        String doc = read(README);
        for (String needle : List.of("--data", "installDist", "Java 21")) {
            assertTrue(doc.contains(needle), "README nema: " + needle);
        }
        for (String demo : DEMO_FILES) {
            assertTrue(doc.contains(demo), "README nema demo datoteku: " + demo);
            assertTrue(Files.isRegularFile(Path.of("demo", demo)), "nema datoteke na disku: demo/" + demo);
        }
    }

    @Test
    void razineSectionCoversPassAndTiers3To5() throws IOException {
        String body = String.join("\n", section(read(README), "## Razine"));
        for (String level : List.of("Pass", "3", "4", "5")) {
            assertTrue(body.contains(level), "odjeljak Razine nema: " + level);
        }
    }

    @Test
    void grammarHasMetaSectionWithAllCommands() throws IOException {
        String doc = read(GRAMMAR);
        assertTrue(doc.lines().map(String::strip).anyMatch(l -> l.equals("## Meta-naredbe")),
                "nedostaje naslov: ## Meta-naredbe");
        for (String cmd : META_COMMANDS) {
            assertTrue(doc.contains("`" + cmd), "GRAMMAR nema meta-naredbu: " + cmd);
        }
        assertTrue(doc.contains(".schema <table>"), "nedostaje .schema <table>");
        assertTrue(doc.contains(".plan <select>"), "nedostaje .plan <select>");
    }

    @Test
    void metaCommandsAreNotInsideSqlBlocks() throws IOException {
        for (String line : sqlBlockLines(read(GRAMMAR))) {
            String s = line.strip();
            assertFalse(s.startsWith("."), "meta-naredba u ```sql bloku: " + s);
        }
    }

    @Test
    void grammarDocumentsLongChainsAndStatementTooComplex() throws IOException {
        String doc = read(GRAMMAR);
        assertTrue(doc.contains("statement too complex"), "nedostaje 'statement too complex'");
        assertTrue(doc.contains("20000"), "nedostaje broj 20000");
        assertTrue(doc.contains("MAX_EXPRESSION_DEPTH"), "nedostaje MAX_EXPRESSION_DEPTH");
    }
}
