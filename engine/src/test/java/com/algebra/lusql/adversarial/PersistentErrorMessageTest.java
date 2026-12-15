package com.algebra.lusql.adversarial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-809: greške koje se uz --data dobivaju običnom upotrebom imaju čistu, dokumentiranu poruku
 * (bez imena Java klase i bez 'internal error'), a višeredni INSERT/UPDATE koji bi pao na
 * 'row too large' odbija se prije prvog zapisa.
 */
class PersistentErrorMessageTest {

    private static final Path DOC = Path.of("docs/ERRORS.md");
    private static final String ROW_TOO_LARGE_T = "row too large: t needs 5020 bytes, page holds 4092";

    @TempDir
    Path tmp;

    private int code;

    private String cli(String... args) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        code = Main.run(args, new ByteArrayInputStream(new byte[0]), ps);
        ps.flush();
        return bos.toString(StandardCharsets.UTF_8);
    }

    private static void assertClean(String out) {
        assertFalse(out.contains("java."), out);
        assertFalse(out.contains("Exception"), out);
        assertFalse(out.contains("internal error"), out);
    }

    private static String x(int n) {
        return "x".repeat(n);
    }

    private static String render(Engine e, String sql) {
        return e.execute(sql).render();
    }

    // ------------------------------------------------------------------ (1)(2) CLI --data

    @Test
    void dataOnPlainFileIsNotADirectory() throws IOException {
        Path file = tmp.resolve("plain.txt");
        Files.writeString(file, "x");
        String out = cli("--data", file.toString());
        assertEquals("error: cannot open database: not a directory: " + file + "\n", out);
        assertEquals(1, code);
        assertClean(out);
        assertEquals("x", Files.readString(file), "datoteka se ne smije dirati");
    }

    @Test
    void dataUnderPlainFileIsIoError() throws IOException {
        Path file = tmp.resolve("plain.txt");
        Files.writeString(file, "x");
        Path sub = file.resolve("sub");
        String out = cli("--data", sub.toString());
        assertEquals("error: cannot open database: i/o error: " + sub + "\n", out);
        assertEquals(1, code);
        assertClean(out);
    }

    // ------------------------------------------------------------------ (3)(4) INSERT

    @Test
    void oversizedInsertIsSqlExceptionWithExactMessage() {
        try (Engine e = Engine.open(tmp.resolve("db"), Engine.DEFAULT_POOL_PAGES)) {
            e.execute("CREATE TABLE t (a INTEGER, b TEXT)");
            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("INSERT INTO t VALUES (1, '" + x(5000) + "')"));
            assertEquals(ROW_TOO_LARGE_T, ex.getMessage());
            assertClean(ex.getMessage());
        }
    }

    @Test
    void multiRowInsertWithOversizedRowWritesNothing() {
        Path dir = tmp.resolve("db");
        String before;
        try (Engine e = Engine.open(dir, Engine.DEFAULT_POOL_PAGES)) {
            e.execute("CREATE TABLE t (a INTEGER, b TEXT)");
            e.execute("INSERT INTO t VALUES (0, 'z')");
            before = render(e, "SELECT * FROM t");
            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("INSERT INTO t VALUES (1, 'a'), (2, '" + x(5000) + "')"));
            assertEquals(ROW_TOO_LARGE_T, ex.getMessage());
            assertEquals(before, render(e, "SELECT * FROM t"));
        }
        try (Engine e = Engine.open(dir, Engine.DEFAULT_POOL_PAGES)) {
            assertEquals(before, render(e, "SELECT * FROM t"));
            assertEquals("1 row inserted", render(e, "INSERT INTO t VALUES (1, 'a')"));
            assertTrue(render(e, "SELECT * FROM t").endsWith("(2 rows)"));
        }
    }

    // ------------------------------------------------------------------ (5) UPDATE + indeks

    @Test
    void multiRowUpdateWithOversizedRowWritesNothingAndKeepsIndex() {
        Path dir = tmp.resolve("db");
        String bigB = x(3500);
        String beforeAll;
        String beforeK1;
        String beforeK2;
        try (Engine e = Engine.open(dir, Engine.DEFAULT_POOL_PAGES)) {
            e.execute("CREATE TABLE u (a INTEGER, b TEXT, c TEXT)");
            // slot 0: kratak c (novi red bi stao), slot 1: c od 1000 znakova (novi red ne staje)
            e.execute("INSERT INTO u VALUES (1, 'k1', 's'), (2, 'k2', '" + x(1000) + "'), (3, 'k3', 't')");
            e.execute("CREATE INDEX ix_u_b ON u (b) USING HASH");
            beforeAll = render(e, "SELECT * FROM u");
            beforeK1 = render(e, "SELECT * FROM u WHERE b = 'k1'");
            beforeK2 = render(e, "SELECT * FROM u WHERE b = 'k2'");
            assertTrue(beforeK1.endsWith("(1 row)"), beforeK1);

            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("UPDATE u SET b = '" + bigB + "'"));
            // 2 + 9 + (5 + 3500) + (5 + 1000) + 4
            assertEquals("row too large: u needs 4525 bytes, page holds 4092", ex.getMessage());

            assertEquals(beforeAll, render(e, "SELECT * FROM u"));
            assertEquals(beforeK1, render(e, "SELECT * FROM u WHERE b = 'k1'"));
            assertEquals(beforeK2, render(e, "SELECT * FROM u WHERE b = 'k2'"));
            assertTrue(render(e, "SELECT * FROM u WHERE b = '" + bigB + "'").endsWith("(0 rows)"));
        }
        try (Engine e = Engine.open(dir, Engine.DEFAULT_POOL_PAGES)) {
            assertEquals(beforeAll, render(e, "SELECT * FROM u"));
            assertEquals(beforeK1, render(e, "SELECT * FROM u WHERE b = 'k1'"));
            assertEquals(beforeK2, render(e, "SELECT * FROM u WHERE b = 'k2'"));

            assertEquals("1 row inserted", render(e, "INSERT INTO u VALUES (4, 'k4', 'w')"));
            assertTrue(render(e, "SELECT * FROM u").endsWith("(4 rows)"));
            assertEquals("1 row updated", render(e, "UPDATE u SET b = '" + bigB + "' WHERE a = 1"));
            assertTrue(render(e, "SELECT a FROM u WHERE b = '" + bigB + "'").endsWith("(1 row)"));
            assertTrue(render(e, "SELECT * FROM u WHERE b = 'k1'").endsWith("(0 rows)"));
        }
    }

    // ------------------------------------------------------------------ (6) in-memory

    @Test
    void inMemoryHasNoRowSizeLimit() {
        Engine e = new Engine();
        e.execute("CREATE TABLE t (a INTEGER, b TEXT)");
        assertEquals("1 row inserted", render(e, "INSERT INTO t VALUES (1, '" + x(5000) + "')"));
        assertEquals("1 row updated", render(e, "UPDATE t SET b = '" + x(6000) + "'"));
    }

    // ------------------------------------------------------------------ (7) skripta

    @Test
    void scriptReportsRowTooLargeAndContinues() throws IOException {
        Path script = tmp.resolve("s.sql");
        Files.writeString(script, "CREATE TABLE t (a INTEGER, b TEXT);\n"
                + "INSERT INTO t VALUES (1, '" + x(5000) + "');\n"
                + "INSERT INTO t VALUES (2, 'ok');\n"
                + "SELECT a FROM t;\n");
        String out = cli("--data", tmp.resolve("db").toString(), script.toString());
        assertEquals(0, code);
        assertTrue(out.startsWith("OK\nerror: " + ROW_TOO_LARGE_T + "\n1 row inserted\n"), out);
        assertTrue(out.contains("(1 row)"), out);
        assertClean(out);
    }

    // ------------------------------------------------------------------ (8) dokument

    private static String section(String doc, String heading) {
        String marker = "\n## " + heading + "\n";
        int start = doc.indexOf(marker);
        assertTrue(start >= 0, "nedostaje naslov '## " + heading + "'");
        int from = start + marker.length();
        int end = doc.indexOf("\n## ", from);
        return end < 0 ? doc.substring(from) : doc.substring(from, end);
    }

    private static List<String> templates(String body) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("(?m)^- `([^`]+)`").matcher(body);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    private static Pattern toRegex(String template) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("<[^>]*>").matcher(template);
        int last = 0;
        while (m.find()) {
            sb.append(Pattern.quote(template.substring(last, m.start()))).append(".+");
            last = m.end();
        }
        sb.append(Pattern.quote(template.substring(last)));
        return Pattern.compile(sb.toString(), Pattern.DOTALL);
    }

    private static boolean matchesAny(List<String> templates, String msg) {
        return templates.stream().anyMatch(t -> toRegex(t).matcher(msg).matches());
    }

    @Test
    void newMessagesAreDocumented() throws IOException {
        String doc = Files.readString(DOC, StandardCharsets.UTF_8);
        List<String> runtime = templates(section(doc, "Greške izvršavanja i pohrane"));
        List<String> cli = templates(section(doc, "CLI i meta-naredbe"));

        assertTrue(matchesAny(runtime, ROW_TOO_LARGE_T), "nedostaje predložak za: " + ROW_TOO_LARGE_T);

        String notDir = "error: cannot open database: not a directory: /tmp/plain.txt";
        String ioErr = "error: cannot open database: i/o error: /tmp/plain.txt/sub";
        assertTrue(cli.contains("error: cannot open database: not a directory: <path>"), cli.toString());
        assertTrue(cli.contains("error: cannot open database: i/o error: <path>"), cli.toString());
        assertTrue(matchesAny(cli, notDir), notDir);
        assertTrue(matchesAny(cli, ioErr), ioErr);
        assertTrue(cli.contains("error: cannot open database: <poruka>"), cli.toString());
    }
}
