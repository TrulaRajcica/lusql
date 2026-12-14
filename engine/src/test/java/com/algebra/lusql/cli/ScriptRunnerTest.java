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
    void executesStatementsSkippingBlankLines() {
        assertEquals("OK\n1 row inserted\n", ScriptRunner.runScript(new com.algebra.lusql.engine.Engine(),
                "CREATE TABLE t (a INTEGER);\n\n  INSERT INTO t VALUES (1);  \n"));
    }

    @Test
    void emptyScript() {
        assertEquals("", ScriptRunner.runScript(new com.algebra.lusql.engine.Engine(), ""));
        assertEquals("", ScriptRunner.runScript(new com.algebra.lusql.engine.Engine(), "  \n-- samo komentar\n"));
    }

    @Test
    void runsFile(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("s.sql");
        Files.writeString(f, "CREATE TABLE t (a INTEGER);\nINSERT INTO t VALUES (1000);\nSELECT a FROM t;",
                StandardCharsets.UTF_8);
        int[] code = new int[1];
        String out = capture(new String[] {f.toString()}, code);
        assertEquals("OK\n1 row inserted\na\n----\n1000\n(1 row)\n", out);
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
