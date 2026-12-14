package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReplTest {

    private static String run(String input) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        new Repl(new BufferedReader(new StringReader(input)), ps).run();
        ps.flush();
        return bos.toString(StandardCharsets.UTF_8);
    }

    @Test
    void firstLineIsBanner() throws IOException {
        String out = run("");
        assertEquals(Repl.BANNER, out.lines().findFirst().orElseThrow());
    }

    @Test
    void executesStatementAfterPrompt() throws IOException {
        assertTrue(run("CREATE TABLE t (a INTEGER);\n").contains(Repl.PROMPT + "OK"));
    }

    @Test
    void blankLinesProduceNoOutput() throws IOException {
        String ls = System.lineSeparator();
        String out = run("\n   \nDROP TABLE nope;\n");
        assertEquals(Repl.BANNER + ls
                + Repl.PROMPT + Repl.PROMPT + Repl.PROMPT + "error: no such table: nope" + ls
                + Repl.PROMPT, out);
    }

    @Test
    void exitStopsLoop() throws IOException {
        assertFalse(run(".exit\nafter\n").contains("after"));
    }

    @Test
    void eofEndsNormally() throws IOException {
        String out = run("x\n");
        assertTrue(out.contains("x"));
    }
}
