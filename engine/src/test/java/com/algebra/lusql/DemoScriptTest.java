package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.engine.Engine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Demo skripte (engine/demo) moraju davati točno očekivani izlaz, bajt po bajt. */
class DemoScriptTest {
    private static final Path DEMO = Path.of("demo");
    private static final String[] TIER_FILES = {"1_pass", "2_join", "3_index"};

    private static byte[] expected(String name) throws IOException {
        return Files.readAllBytes(DEMO.resolve(name + ".out"));
    }

    private static void assertSameBytes(String what, byte[] expected, byte[] actual) {
        if (!java.util.Arrays.equals(expected, actual)) {
            assertEquals(new String(expected, StandardCharsets.UTF_8),
                    new String(actual, StandardCharsets.UTF_8), what);
        }
        assertArrayEquals(expected, actual, what);
    }

    @Test
    void inProcessTiersMatchOutputBytes() throws Exception {
        for (String f : TIER_FILES) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
            int code = Main.run(new String[] {"demo/" + f + ".sql"}, new ByteArrayInputStream(new byte[0]), ps);
            ps.flush();
            assertEquals(0, code, f);
            assertSameBytes(f, expected(f), bos.toByteArray());
        }
    }

    private static String location(Class<?> c) {
        try {
            return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Pokreće pravi child JVM nad lusql Main i vraća {izlazni kod, bajtovi izlaza}. */
    private static Object[] runChild(String... args) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        List<String> cmd = new ArrayList<>(List.of(java.toString(), "-Dstdout.encoding=UTF-8", "-cp",
                location(Engine.class), "com.algebra.lusql.cli.Main"));
        cmd.addAll(List.of(args));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        byte[][] holder = new byte[1][];
        Thread reader = new Thread(() -> {
            try {
                holder[0] = p.getInputStream().readAllBytes();
            } catch (IOException e) {
                holder[0] = ("<read error: " + e + ">").getBytes(StandardCharsets.UTF_8);
            }
        }, "demo-child-stdout");
        reader.setDaemon(true);
        reader.start();
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new AssertionError("child did not exit in 30 s: " + String.join(" ", args));
        }
        reader.join(TimeUnit.SECONDS.toMillis(30));
        return new Object[] {p.exitValue(), holder[0]};
    }

    @Test
    @Timeout(120)
    void persistenceTierSurvivesNewProcess(@TempDir Path dir) throws Exception {
        Object[] first = runChild("--data", dir.toString(), "demo/4_persist_write.sql");
        assertEquals(0, first[0], new String((byte[]) first[1], StandardCharsets.UTF_8));
        assertSameBytes("4_persist_write", expected("4_persist_write"), (byte[]) first[1]);

        try (var s = Files.list(dir)) {
            assertTrue(s.findAny().isPresent(), "data directory must not be empty between runs");
        }

        Object[] second = runChild("--data", dir.toString(), "demo/5_persist_read.sql");
        assertEquals(0, second[0], new String((byte[]) second[1], StandardCharsets.UTF_8));
        assertSameBytes("5_persist_read", expected("5_persist_read"), (byte[]) second[1]);
    }

    @Test
    void persistReadOutputShowsRowAndIndexScan() throws Exception {
        String out = new String(expected("5_persist_read"), StandardCharsets.UTF_8);
        assertTrue(out.lines().anyMatch(l -> l.contains("1000")), out);
        assertTrue(out.lines().anyMatch(l -> l.startsWith("└─ IndexScan(")), out);
    }

    @Test
    void outputsAreWellFormed() throws Exception {
        for (String f : new String[] {"1_pass", "2_join", "3_index", "4_persist_write", "5_persist_read"}) {
            byte[] b = expected(f);
            for (byte x : b) {
                assertFalse(x == '\r', f + " must not contain \\r");
            }
            assertEquals('\n', b[b.length - 1], f);
            assertFalse(new String(b, StandardCharsets.UTF_8).contains("internal error"), f);
        }
    }

    @Test
    void runDemoScriptReferencesAllSteps() throws Exception {
        String sh = Files.readString(DEMO.resolve("run_demo.sh"), StandardCharsets.UTF_8);
        assertTrue(sh.contains("--data"));
        assertTrue(sh.contains("set -euo pipefail"));
        int pos = -1;
        for (String f : new String[] {"1_pass.sql", "2_join.sql", "3_index.sql", "4_persist_write.sql",
                "5_persist_read.sql"}) {
            int at = sh.indexOf(f, pos + 1);
            assertTrue(at > pos, f + " missing or out of order in run_demo.sh");
            pos = at;
        }
        assertTrue(new File(DEMO.toFile(), "run_demo.sh").isFile());
    }
}
