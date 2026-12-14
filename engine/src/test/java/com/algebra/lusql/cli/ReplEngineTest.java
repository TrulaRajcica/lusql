package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

class ReplEngineTest {

    private static List<String> run(String input) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        new Repl(new BufferedReader(new StringReader(input)), ps).run();
        ps.flush();
        return Arrays.asList(bos.toString(StandardCharsets.UTF_8).split("\\R"));
    }

    @Test
    void fullSession() throws IOException {
        String input = String.join("\n",
                "CREATE TABLE users (id INTEGER NOT NULL,",
                "  name TEXT, age INTEGER);",
                "INSERT INTO users VALUES (1, 'Ada', 30), (1000, 'Zoe', NULL);",
                "SELECT name FROM users WHERE age = 30;",
                "UPDATE users SET age = 31 WHERE id = 1000;",
                "SELECT * FROM users WHERE age <> 30;",
                "SELEC oops;",
                "ALTER TABLE users ADD COLUMN active BOOLEAN;",
                "DELETE FROM users WHERE age = 30;",
                ".tables",
                ".schema users",
                "DROP TABLE users;",
                ".tables",
                ".exit") + "\n";
        List<String> expected = List.of(
                Repl.BANNER,
                "lusql>    ...> OK",
                "lusql> 2 rows inserted",
                "lusql> name",
                "----",
                "Ada",
                "(1 row)",
                "lusql> 1 row updated",
                "lusql> id   | name | age",
                "-----+------+----",
                "1000 | Zoe  | 31",
                "(1 row)",
                "lusql> error: parse error at line 1, column 1: expected statement but found SELEC",
                "lusql> OK",
                "lusql> 1 row deleted",
                "lusql> users",
                "lusql> CREATE TABLE users (id INTEGER NOT NULL, name TEXT, age INTEGER, active BOOLEAN);",
                "lusql> OK",
                "lusql> (no tables)",
                "lusql> ");
        assertEquals(expected, run(input));
    }

    @Test
    void twoStatementsOnOneLine() throws IOException {
        List<String> out = run("CREATE TABLE a (x INTEGER); CREATE TABLE b (y INTEGER);\n");
        assertEquals(2, out.stream().filter(l -> l.equals("OK") || l.endsWith("> OK")).count());
    }

    @Test
    void metaCommands() throws IOException {
        assertTrue(run(".help\n").contains("lusql> SQL statements end with ';'"));
        assertTrue(run(".foo\n").contains("lusql> error: unknown command: .foo"));
        assertTrue(run(".schema\n").contains("lusql> error: usage: .schema <table>"));
        assertTrue(run(".schema nope\n").contains("lusql> error: no such table: nope"));
    }

    @Test
    void incompleteStatementAtEofIsExecuted() throws IOException {
        List<String> out = run("SELECT * FROM nope\n");
        assertTrue(out.contains("lusql>    ...> error: no such table: nope"));
    }
}
