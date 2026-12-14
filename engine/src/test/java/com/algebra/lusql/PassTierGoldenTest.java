package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class PassTierGoldenTest {
    private static final String SQL = "src/test/sql/pass_tier.sql";
    private static final String OUT = "src/test/sql/pass_tier.out";

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void scriptRunnerMatchesGolden() throws Exception {
        String script = read(SQL);
        String golden = read(OUT);
        assertEquals(golden.strip(), ScriptRunner.runScript(new Engine(), script).replace("\r\n", "\n").strip());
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
        assertEquals(golden.strip(), actual.strip());
    }

    @Test
    void coverage() throws Exception {
        String script = read(SQL);
        for (String kw : new String[] {"CREATE TABLE", "DROP TABLE", "DROP TABLE IF EXISTS", "ALTER TABLE",
                "INSERT INTO", "UPDATE", "DELETE FROM", "SELECT"}) {
            assertTrue(script.contains(kw), "script lacks " + kw);
        }
        String golden = read(OUT);
        assertFalse(golden.contains("internal error"));
        long errors = golden.lines().filter(l -> l.startsWith("error: ")).count();
        assertTrue(errors >= 7, "errors: " + errors);
        for (String s : new String[] {
                "name | age\n-----+----\nCy   | 40\n(1 row)",
                "error: table already exists: t",
                "error: no such table: nope",
                "error: duplicate column: a",
                "unknown type: FOO",
                "error: type mismatch: cannot compare INTEGER with TEXT",
                "error: type mismatch: column age is INTEGER but value is TEXT",
                "1 row inserted",
                "1 row updated",
                "1 row deleted",
                "0 rows updated",
                "4 rows deleted",
                "(0 rows)"}) {
            assertTrue(golden.contains(s), "golden lacks: " + s);
        }
    }
}
