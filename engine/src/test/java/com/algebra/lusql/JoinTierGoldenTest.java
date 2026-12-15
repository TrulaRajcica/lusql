package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.StatementSplitter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class JoinTierGoldenTest {
    private static final String SQL = "src/test/sql/join_tier.sql";
    private static final String OUT = "src/test/sql/join_tier.out";
    private static final Pattern SEPARATOR = Pattern.compile("[-+]+");
    private static final Pattern COUNT_LINE = Pattern.compile("\\(\\d+ rows?\\)");

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** Sortira podatkovne retke u svakom bloku tablice; sve ostalo ostaje isto. */
    static String normalize(String text) {
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < lines.length) {
            if (i + 1 < lines.length && !lines[i].isEmpty() && SEPARATOR.matcher(lines[i + 1]).matches()) {
                out.add(lines[i]);
                out.add(lines[i + 1]);
                int j = i + 2;
                List<String> data = new ArrayList<>();
                while (j < lines.length && !COUNT_LINE.matcher(lines[j]).matches()) {
                    data.add(lines[j]);
                    j++;
                }
                Collections.sort(data);
                out.addAll(data);
                if (j < lines.length) {
                    out.add(lines[j]);
                    j++;
                }
                i = j;
            } else {
                out.add(lines[i]);
                i++;
            }
        }
        return String.join("\n", out);
    }

    @Test
    void scriptRunnerMatchesGolden() throws Exception {
        String script = read(SQL);
        String golden = read(OUT);
        assertEquals(normalize(golden).strip(),
                normalize(ScriptRunner.runScript(new Engine(), script)).strip());
    }

    @Test
    void mainScriptModeMatchesGolden() throws Exception {
        String golden = read(OUT);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        int code = Main.run(new String[] {SQL}, new ByteArrayInputStream(new byte[0]), ps);
        ps.flush();
        assertEquals(0, code);
        String actual = bos.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertEquals(normalize(golden).strip(), normalize(actual).strip());
    }

    @Test
    void normalizeIgnoresRowOrderOnly() {
        String a = "name | n\n-----+--\nAda  | 1\nCy   | 2\nBen  | 3\n(3 rows)\nerror: x";
        String b = "name | n\n-----+--\nBen  | 3\nAda  | 1\nCy   | 2\n(3 rows)\nerror: x";
        String c = "name | n\n-----+--\nBen  | 3\nAda  | 1\nCy   | 9\n(3 rows)\nerror: x";
        assertEquals(normalize(a), normalize(b));
        assertNotEquals(normalize(a), normalize(c));
        // retci izvan blokova se ne sortiraju
        assertNotEquals(normalize("error: b\nerror: a"), normalize("error: a\nerror: b"));
    }

    @Test
    void coverage() throws Exception {
        String script = read(SQL);
        long joinStatements = 0;
        long doubleJoins = 0;
        Pattern join = Pattern.compile("\\bJOIN\\b");
        for (String piece : StatementSplitter.split(script)) {
            String code = piece.replaceAll("--[^\n]*", "");
            Matcher m = join.matcher(code);
            int n = 0;
            while (m.find()) {
                n++;
            }
            if (n >= 1) {
                joinStatements++;
            }
            if (n >= 2) {
                doubleJoins++;
            }
        }
        assertTrue(joinStatements >= 10, "join statements: " + joinStatements);
        assertTrue(doubleJoins >= 3, "double joins: " + doubleJoins);

        String golden = read(OUT);
        assertFalse(golden.contains("internal error"));
        assertFalse(golden.contains("joins are not executable"));
        assertFalse(golden.contains("Zoe"), "Zoe must not appear in any join result");
        long errors = golden.lines().filter(l -> l.startsWith("error: ")).count();
        assertTrue(errors >= 3, "errors: " + errors);
        for (String s : new String[] {
                "error: ambiguous column: name",
                "error: no such table or alias: ",
                "error: duplicate table alias: ",
                "expected end of input but found LEFT",
                "(3 rows)",
                "(0 rows)",
                "Zagreb", "Split", "50", "20", "99"}) {
            assertTrue(golden.contains(s), "golden lacks: " + s);
        }
    }
}
