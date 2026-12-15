package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.lexer.Lexer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Provjerava da engine/docs/GRAMMAR.md odgovara stvarnom parseru. Radni direktorij testa je engine/. */
class GrammarDocTest {

    private static final Path DOC = Path.of("docs/GRAMMAR.md");

    private static final List<String> HEADINGS = List.of(
            "## Leksička pravila", "## Naredbe", "## Izrazi i precedencija", "## Tipovi",
            "## Greške", "## Primjeri", "## Izvan opsega");

    private static String doc() throws IOException {
        return Files.readString(DOC, StandardCharsets.UTF_8);
    }

    /**
     * Vraća retke unutar fenced blokova koji počinju točno zadanom oznakom (nakon strip()).
     * Blok završava sljedećom linijom "```".
     */
    private static List<String> blockLines(String doc, String opening) {
        List<String> out = new ArrayList<>();
        boolean inside = false;
        for (String line : doc.split("\\R", -1)) {
            String s = line.strip();
            if (!inside) {
                if (s.equals(opening)) {
                    inside = true;
                }
            } else if (s.equals("```")) {
                inside = false;
            } else {
                out.add(line);
            }
        }
        assertFalse(inside, "nezatvoren blok " + opening);
        return out;
    }

    @Test
    void documentHasAllSevenHeadings() throws IOException {
        List<String> lines = doc().lines().map(String::strip).toList();
        for (String heading : HEADINGS) {
            assertTrue(lines.contains(heading), "nedostaje naslov: " + heading);
        }
    }

    @Test
    void keywordsTypeNamesAndBooleanLiteralsAppearAsWords() throws IOException {
        String d = doc();
        Set<String> words = new TreeSet<>(Lexer.KEYWORDS);
        words.add("TRUE");
        words.add("FALSE");
        words.addAll(List.of("INTEGER", "BIGINT", "TEXT", "VARCHAR", "BOOLEAN"));
        for (String w : words) {
            assertTrue(Pattern.compile("\\b" + w + "\\b").matcher(d).find(), "nedostaje riječ: " + w);
        }
    }

    @Test
    void sqlBlocksParseAndCoverAllStatementKinds() throws IOException {
        List<String> lines = blockLines(doc(), "```sql");
        assertFalse(lines.isEmpty(), "nema ```sql blokova");
        List<Statement> statements = Parser.parseAll(String.join("\n", lines));
        Set<Class<?>> kinds = statements.stream()
                .map(Object::getClass)
                .collect(Collectors.toSet());
        Set<Class<?>> permitted = new HashSet<>(Arrays.asList(Statement.class.getPermittedSubclasses()));
        assertEquals(8, permitted.size());
        assertEquals(permitted, kinds);
    }

    @Test
    void invalidBlockLinesAreRejectedByParser() throws IOException {
        List<String> lines = blockLines(doc(), "```sql-invalid").stream()
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .toList();
        assertTrue(lines.size() >= 10, "premalo redaka u ```sql-invalid: " + lines.size());
        for (String line : lines) {
            assertThrows(ParseException.class, () -> Parser.parse(line), line);
        }
        for (String marker : List.of("JOIN", "ORDER BY", "GROUP BY", "CREATE INDEX", "COUNT(", "!=", "+")) {
            assertTrue(lines.stream().anyMatch(l -> l.contains(marker)), "nedostaje primjer s: " + marker);
        }
    }

    @Test
    void documentContainsPrecedenceAndErrorFormatExamples() throws IOException {
        String d = doc();
        assertTrue(d.contains("a OR b AND c"), "nedostaje primjer precedencije");
        assertTrue(d.contains("parse error at line"), "nedostaje format greške");
    }
}
