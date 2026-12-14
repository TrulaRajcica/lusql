package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptRunnerTest {
    private static final ByteArrayInputStream NO_IN = new ByteArrayInputStream(new byte[0]);

    private static String capture(String[] args, int[] code) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        code[0] = Main.run(args, NO_IN, ps);
        ps.flush();
        return bos.toString(StandardCharsets.UTF_8);
    }

    @Test
    void echoesNonBlankLines() {
        assertEquals("a\nb\n", ScriptRunner.runScript("a\n\n  b  \n"));
    }

    @Test
    void emptyScript() {
        assertEquals("", ScriptRunner.runScript(""));
    }

    @Test
    void runsFile(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("s.sql");
        Files.writeString(f, "SELECT 1;\nx", StandardCharsets.UTF_8);
        int[] code = new int[1];
        String out = capture(new String[] {f.toString()}, code);
        assertEquals("SELECT 1;\nx\n", out);
        assertEquals(0, code[0]);
    }

    @Test
    void missingFile(@TempDir Path dir) throws Exception {
        int[] code = new int[1];
        String out = capture(new String[] {dir.resolve("nope.sql").toString()}, code);
        assertTrue(out.startsWith("error: cannot read file:"));
        assertEquals(1, code[0]);
    }

    @Test
    void tooManyArgs() throws Exception {
        int[] code = new int[1];
        capture(new String[] {"a", "b"}, code);
        assertEquals(2, code[0]);
    }
}
