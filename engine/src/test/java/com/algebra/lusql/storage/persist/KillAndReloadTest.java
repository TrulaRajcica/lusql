package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.executor.Result;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Trajnost dokazana stvarnom smrću procesa (spec §12 Track A): pravi lusql CLI ubijen SIGKILL-om
 * i {@link CrashDriver} koji umire s halt(77) između zapisa cataloga i zapisa redova. Nakon smrti
 * djeteta baza se otvara u ovom JVM-u kroz {@link Engine#open}; očekivanja daje in-memory Engine
 * (oracle) nad istim naredbama.
 */
class KillAndReloadTest {

    private static final long LINE_TIMEOUT_SECONDS = 30;
    private static final String CLI_MAIN = "com.algebra.lusql.cli.Main";

    @TempDir
    Path tmp;

    // ------------------------------------------------------------------ child JVM

    /** Dijete-JVM sa stdout čitačem i stdin piscem u zasebnim nitima (nema deadlocka na pipeu). */
    private static final class Child implements AutoCloseable {
        final Process process;
        private final BlockingQueue<Optional<String>> lines = new LinkedBlockingQueue<>();
        private final StringBuffer transcript = new StringBuffer();
        private final Thread reader;

        private Child(Process process) {
            this.process = process;
            this.reader = new Thread(this::pump, "child-stdout");
            this.reader.setDaemon(true);
            this.reader.start();
        }

        static Child start(String mainClass, String... args) throws IOException {
            Path java = Path.of(System.getProperty("java.home"), "bin", "java");
            String cp = location(Engine.class) + File.pathSeparator + location(CrashDriver.class);
            List<String> cmd = new ArrayList<>(List.of(java.toString(), "-Xmx64m", "-cp", cp, mainClass));
            cmd.addAll(List.of(args));
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            return new Child(p);
        }

        private static String location(Class<?> c) {
            try {
                return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
            } catch (URISyntaxException e) {
                throw new IllegalStateException(e);
            }
        }

        private void pump() {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    transcript.append(line).append('\n');
                    lines.add(Optional.of(line));
                }
            } catch (IOException e) {
                transcript.append("<stdout read error: ").append(e).append(">\n");
            } finally {
                lines.add(Optional.empty());
            }
        }

        /** Piše tekst u stdin djeteta u zasebnoj niti; greška pisanja nakon kill-a se ignorira. */
        void feed(String text, boolean closeStdin) {
            Thread writer = new Thread(() -> {
                OutputStream os = process.getOutputStream();
                try {
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    if (closeStdin) {
                        os.close();
                    }
                } catch (IOException ignored) {
                    // dijete je ubijeno dok smo pisali: očekivano
                }
            }, "child-stdin");
            writer.setDaemon(true);
            writer.start();
        }

        String transcript() {
            return transcript.toString();
        }

        /** Čeka redak koji zadovoljava uvjet; na isteku roka ili EOF-u test pada s cijelim izlazom. */
        String awaitLine(Predicate<String> cond, String what) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(LINE_TIMEOUT_SECONDS);
            while (true) {
                long left = deadline - System.nanoTime();
                Optional<String> next = left <= 0 ? null : lines.poll(left, TimeUnit.NANOSECONDS);
                if (next == null) {
                    fail("timeout waiting for " + what + "; child output so far:\n" + transcript());
                }
                if (next.isEmpty()) {
                    lines.add(next); // EOF ostaje vidljiv
                    fail("child output ended before " + what + "; child output:\n" + transcript());
                }
                if (cond.test(next.get())) {
                    return next.get();
                }
            }
        }

        /** Čeka kraj procesa (s rokom) i do kraja pročitan izlaz; vraća izlazni kod. */
        int awaitExit() throws InterruptedException {
            if (!process.waitFor(LINE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                fail("child did not exit in time; child output so far:\n" + transcript());
            }
            reader.join(TimeUnit.SECONDS.toMillis(LINE_TIMEOUT_SECONDS));
            return process.exitValue();
        }

        void kill() throws InterruptedException {
            process.destroyForcibly();
            if (!process.waitFor(LINE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                fail("child did not die after destroyForcibly; output:\n" + transcript());
            }
            reader.join(TimeUnit.SECONDS.toMillis(LINE_TIMEOUT_SECONDS));
        }

        @Override
        public void close() throws InterruptedException {
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
        }
    }

    // ------------------------------------------------------------------ pomoćnici

    private static Engine oracle(List<String> statements) {
        Engine e = new Engine();
        for (String sql : statements) {
            e.execute(sql);
        }
        return e;
    }

    private static List<String> prefix(List<String> statements) {
        return statements.subList(0, statements.size() - 1);
    }

    /** Isti stupci i isti redovi istim redom; vrijednosti samo kroz equals. */
    private static void assertSameRows(Result expected, Result actual) {
        assertEquals(expected.columns(), actual.columns());
        List<Object[]> e = expected.rows();
        List<Object[]> a = actual.rows();
        assertEquals(e.size(), a.size(), "row count");
        for (int i = 0; i < e.size(); i++) {
            assertEquals(expected.columns().size(), a.get(i).length, "values in row " + i);
            assertArrayEquals(e.get(i), a.get(i), "row " + i);
        }
    }

    /** Render s abecedno složenim redovima podataka (poredak indeksnog i seq scana smije se razlikovati). */
    private static String sortedRender(Result r) {
        String[] lines = r.render().split("\n", -1);
        List<String> data = new ArrayList<>(Arrays.asList(lines).subList(2, lines.length - 1));
        Collections.sort(data);
        List<String> out = new ArrayList<>();
        out.add(lines[0]);
        out.add(lines[1]);
        out.addAll(data);
        out.add(lines[lines.length - 1]);
        return String.join("\n", out);
    }

    private static List<String> filesWithStem(Path dir, String table) throws IOException {
        String stem = PersistentStorage.fileStem(table);
        List<String> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                if (name.startsWith(stem + ".")) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    /** Pokreće CrashDriver scenarij i provjerava da je umro točno u točki halta (kod 77). */
    private String runCrash(Path dir, String scenario, int expectedOks) throws Exception {
        try (Child child = Child.start(CrashDriver.class.getName(), dir.toString(), scenario)) {
            child.feed("", true);
            int code = child.awaitExit();
            String out = child.transcript();
            assertEquals(CrashDriver.HALT_CODE, code, "halt did not happen at the scenario point; output:\n" + out);
            for (int i = 1; i <= expectedOks; i++) {
                assertTrue(out.contains("ok " + i + "\n"), "missing 'ok " + i + "'; output:\n" + out);
            }
            assertFalse(out.contains("ok " + (expectedOks + 1) + "\n"),
                    "statement " + (expectedOks + 1) + " returned before halt; output:\n" + out);
            return out;
        }
    }

    private static final String CLI_CREATE = "CREATE TABLE t (id INTEGER, v TEXT);";
    private static final String CLI_INSERT = "INSERT INTO t VALUES (1,'a'),(2,'b');";

    // ------------------------------------------------------------------ (1) kill pravog CLI-ja

    @Test
    @Timeout(60)
    void sigkillOfRealCliKeepsConfirmedData() throws Exception {
        Path dir = tmp.resolve("db");
        try (Child child = Child.start(CLI_MAIN, "--data", dir.toString())) {
            child.feed(CLI_CREATE + "\n" + CLI_INSERT + "\n", false); // bez .exit, stdin ostaje otvoren
            child.awaitLine(l -> l.contains("2 rows inserted"), "'2 rows inserted'");
            child.kill();
            assertNotEquals(0, child.process.exitValue(),
                    "child must die from the kill, not exit cleanly; output:\n" + child.transcript());
        }
        Engine oracle = oracle(List.of(CLI_CREATE, CLI_INSERT));
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(oracle.execute("SELECT * FROM t").render(), e.execute("SELECT * FROM t").render());
            assertSameRows(oracle.execute("SELECT * FROM t"), e.execute("SELECT * FROM t"));
            assertEquals("CREATE TABLE t (id INTEGER, v TEXT);", e.schemaSql("t"));
            assertEquals(oracle.schemaSql("t"), e.schemaSql("t"));
        }
    }

    // ------------------------------------------------------------------ (2) kill usred niza naredbi

    @Test
    @Timeout(60)
    void sigkillMidStreamNeverLosesConfirmedStatements() throws Exception {
        Path dir = tmp.resolve("db");
        StringBuilder in = new StringBuilder();
        in.append("CREATE TABLE t (id INTEGER, v TEXT);\n");
        in.append("CREATE INDEX idx_t_id ON t(id) USING HASH;\n");
        for (int s = 0; s < 50; s++) {
            in.append("INSERT INTO t VALUES ");
            for (int i = 0; i < 100; i++) {
                int id = s * 100 + i;
                if (i > 0) {
                    in.append(',');
                }
                in.append('(').append(id).append(", 'v").append(id).append("')");
            }
            in.append(";\n");
        }
        try (Child child = Child.start(CLI_MAIN, "--data", dir.toString())) {
            child.feed(in.toString(), false);
            for (int k = 1; k <= 20; k++) {
                child.awaitLine(l -> l.contains("100 rows inserted"), "confirmation #" + k + " '100 rows inserted'");
            }
            child.kill();
            assertNotEquals(0, child.process.exitValue(), "output:\n" + child.transcript());
        }
        try (Engine e = Engine.open(dir, 8)) {
            Result all = e.execute("SELECT * FROM t"); // svaki red se mora dekodirati
            List<Object[]> rows = all.rows();
            assertTrue(rows.size() >= 2000, "confirmed rows lost: only " + rows.size());
            Map<Long, Integer> seen = new HashMap<>();
            for (Object[] r : rows) {
                assertEquals(2, r.length);
                Long id = (Long) r[0];
                assertEquals("v" + id, r[1], "value shifted for id " + id);
                Integer prev = seen.put(id, 1);
                assertNull(prev, "duplicate id " + id);
            }
            for (long id = 0; id < 2000; id++) {
                assertTrue(seen.containsKey(id), "confirmed id missing: " + id);
            }
            // insert piše redove redom, pa preživjeli redovi su neprekinut prefiks 0..n-1
            for (long id = 0; id < rows.size(); id++) {
                assertTrue(seen.containsKey(id), "gap at id " + id);
            }
            assertTrue(e.explain("SELECT * FROM t WHERE id = 1999").contains("IndexScan(t, idx_t_id, id = 1999)"),
                    e.explain("SELECT * FROM t WHERE id = 1999"));
            Result one = e.execute("SELECT * FROM t WHERE id = 1999");
            assertEquals(1, one.rows().size());
            assertArrayEquals(new Object[] {1999L, "v1999"}, one.rows().get(0));
            long last = rows.size() - 1;
            assertEquals(1, e.execute("SELECT * FROM t WHERE id = " + last).rows().size());
        }
    }

    // ------------------------------------------------------------------ (3) kill između zapisa

    @Test
    @Timeout(60)
    void alterBeforeSave() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("alter-before-save").statements();
        runCrash(dir, "alter-before-save", 2);
        Engine before = oracle(prefix(stmts));
        Engine after = oracle(stmts);
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(before.schemaSql("users"), e.schemaSql("users"));
            assertEquals("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER);", e.schemaSql("users"));
            assertEquals(before.execute("SELECT * FROM users").render(), e.execute("SELECT * FROM users").render());
            assertSameRows(before.execute("SELECT * FROM users"), e.execute("SELECT * FROM users"));
            List<Object[]> rows = e.execute("SELECT * FROM users").rows();
            assertArrayEquals(new Object[] {1L, "Ada", 30L}, rows.get(0));
            assertArrayEquals(new Object[] {2L, "Ben", null}, rows.get(1));
            assertArrayEquals(new Object[] {3L, "Cy", 40L}, rows.get(2));

            assertEquals("OK", e.execute("ALTER TABLE users ADD COLUMN city TEXT").render());
            assertEquals(after.schemaSql("users"), e.schemaSql("users"));
            assertSameRows(after.execute("SELECT * FROM users"), e.execute("SELECT * FROM users"));
        }
    }

    @Test
    @Timeout(60)
    void alterAfterSave() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("alter-after-save").statements();
        runCrash(dir, "alter-after-save", 2);
        Engine before = oracle(prefix(stmts));
        Engine after = oracle(stmts); // catalog first: ALTER je potvrđen čim je catalog spremljen
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(after.schemaSql("users"), e.schemaSql("users"));
            assertTrue(e.schemaSql("users").contains("city TEXT"), e.schemaSql("users"));
            String old = "SELECT id, name, age FROM users";
            assertSameRows(before.execute(old), e.execute(old));
            List<Object[]> rows = e.execute("SELECT * FROM users").rows();
            assertEquals(3, rows.size());
            assertArrayEquals(new Object[] {1L, "Ada", 30L, null}, rows.get(0));
            assertArrayEquals(new Object[] {2L, "Ben", null, null}, rows.get(1));
            assertArrayEquals(new Object[] {3L, "Cy", 40L, null}, rows.get(2));
            assertEquals(after.execute("SELECT * FROM users").render(), e.execute("SELECT * FROM users").render());
            assertThrows(SqlException.class, () -> e.execute("ALTER TABLE users ADD COLUMN city TEXT"));
        }
    }

    @Test
    @Timeout(60)
    void rowsAfterAlter() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("rows-after-alter").statements();
        runCrash(dir, "rows-after-alter", stmts.size());
        Engine after = oracle(stmts);
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(after.schemaSql("users"), e.schemaSql("users"));
            assertEquals(after.execute("SELECT * FROM users").render(), e.execute("SELECT * FROM users").render());
            assertSameRows(after.execute("SELECT * FROM users"), e.execute("SELECT * FROM users"));
            List<Object[]> rows = e.execute("SELECT * FROM users").rows();
            assertEquals(4, rows.size());
            for (Object[] r : rows) {
                assertEquals(4, r.length);
            }
            assertArrayEquals(new Object[] {1L, "Ada", 30L, "Zagreb"}, rows.get(0));
            assertArrayEquals(new Object[] {2L, "Ben", null, null}, rows.get(1));
            assertArrayEquals(new Object[] {3L, "Cy", 40L, null}, rows.get(2));
            assertArrayEquals(new Object[] {4L, "Dee", 22L, "Split"}, rows.get(3));
        }
    }

    @Test
    @Timeout(60)
    void dropAfterSave() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("drop-after-save").statements();
        runCrash(dir, "drop-after-save", 3);
        assertFalse(filesWithStem(dir, "t").isEmpty(), "halt must happen before storage.dropTable");
        Engine after = oracle(stmts);
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(after.tableNames(), e.tableNames());
            assertFalse(e.tableNames().contains("t"));
            assertEquals(List.of(), filesWithStem(dir, "t"));

            String create = "CREATE TABLE t (a INTEGER, b TEXT)";
            assertEquals("OK", e.execute(create).render());
            after.execute(create);
            String select = after.execute("SELECT * FROM t").render();
            assertTrue(select.contains("(0 rows)"), select);
            assertEquals(select, e.execute("SELECT * FROM t").render());
            String index = "CREATE INDEX idx_t ON t(a) USING HASH";
            assertEquals("OK", e.execute(index).render());
            after.execute(index);
            String byKey = "SELECT * FROM t WHERE a = 1";
            assertTrue(e.explain(byKey).contains("IndexScan(t, idx_t, a = 1)"), e.explain(byKey));
            assertEquals(after.execute(byKey).render(), e.execute(byKey).render());
            assertEquals(0, e.execute(byKey).rows().size());
        }
    }

    @Test
    @Timeout(60)
    void createAfterSave() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("create-after-save").statements();
        runCrash(dir, "create-after-save", 0);
        assertEquals(List.of(), filesWithStem(dir, "t"), "halt must happen before storage.createTable");
        Engine after = oracle(stmts);
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(after.tableNames(), e.tableNames());
            assertEquals(List.of("t"), e.tableNames());
            String select = after.execute("SELECT * FROM t").render();
            assertTrue(select.contains("(0 rows)"), select);
            assertEquals(select, e.execute("SELECT * FROM t").render());
            String insert = "INSERT INTO t VALUES (1),(2)";
            assertEquals(after.execute(insert).render(), e.execute(insert).render());
            assertSameRows(after.execute("SELECT * FROM t"), e.execute("SELECT * FROM t"));
        }
        try (Engine e = Engine.open(dir, 8)) {
            assertSameRows(after.execute("SELECT * FROM t"), e.execute("SELECT * FROM t"));
        }
    }

    @Test
    @Timeout(60)
    void indexAfterSave() throws Exception {
        Path dir = tmp.resolve("db");
        List<String> stmts = CrashDriver.scenario("index-after-save").statements();
        runCrash(dir, "index-after-save", 2);
        Engine before = oracle(prefix(stmts));
        try (Engine e = Engine.open(dir, 8)) {
            String sql = "SELECT * FROM t WHERE a = 3";
            assertTrue(e.explain(sql).contains("IndexScan(t, idx_t_a, a = 3)"), e.explain(sql));
            Result r = e.execute(sql);
            assertEquals(10, r.rows().size(), r.render());
            assertEquals(sortedRender(before.execute(sql)), sortedRender(r));
            for (Object[] row : r.rows()) {
                assertEquals(3L, row[0]);
                long i = Long.parseLong(((String) row[1]).substring(1));
                assertEquals(3L, i % 10, "value shifted: " + Arrays.toString(row));
            }
            String range = "SELECT * FROM t WHERE a >= 8";
            assertTrue(e.explain(range).contains("IndexScan(t, idx_t_a"), e.explain(range));
            assertEquals(sortedRender(before.execute(range)), sortedRender(e.execute(range)));
            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("CREATE INDEX idx_t_a ON t(a) USING BTREE"));
            assertEquals("index already exists: idx_t_a", ex.getMessage());
            assertSameRows(before.execute("SELECT * FROM t"), e.execute("SELECT * FROM t"));
        }
    }

    // ------------------------------------------------------------------ (4) čisto zatvaranje

    @Test
    @Timeout(60)
    void cleanExitBaseline() throws Exception {
        Path dir = tmp.resolve("db");
        try (Child child = Child.start(CLI_MAIN, "--data", dir.toString())) {
            child.feed(CLI_CREATE + "\n" + CLI_INSERT + "\n.exit\n", true);
            int code = child.awaitExit();
            assertEquals(0, code, "output:\n" + child.transcript());
            assertTrue(child.transcript().contains("2 rows inserted"), child.transcript());
        }
        Engine oracle = oracle(List.of(CLI_CREATE, CLI_INSERT));
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(oracle.execute("SELECT * FROM t").render(), e.execute("SELECT * FROM t").render());
            assertSameRows(oracle.execute("SELECT * FROM t"), e.execute("SELECT * FROM t"));
            assertEquals(oracle.schemaSql("t"), e.schemaSql("t"));
        }
    }
}
