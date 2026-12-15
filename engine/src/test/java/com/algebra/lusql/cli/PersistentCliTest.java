package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.storage.persist.CatalogFile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PersistentCliTest {
    @TempDir
    Path tmp;

    private int code;

    private String run(String input, String... args) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        code = Main.run(args, new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), out);
        out.flush();
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static String expectedSelect() {
        Engine e = new Engine();
        ScriptRunner.executeOne(e, "CREATE TABLE t (id INTEGER, v TEXT);");
        ScriptRunner.executeOne(e, "INSERT INTO t VALUES (1,'a'),(2,'b');");
        return ScriptRunner.executeOne(e, "SELECT * FROM t;");
    }

    @Test
    void replPersistsAcrossRuns() throws Exception {
        String dir = tmp.resolve("db").toString();
        String out1 = run("CREATE TABLE t (id INTEGER, v TEXT);\nINSERT INTO t VALUES (1,'a'),(2,'b');\n.exit\n",
                "--data", dir);
        assertEquals(0, code);
        assertTrue(out1.contains("2 rows inserted"), out1);
        String out2 = run("SELECT * FROM t;\n", "--data", dir);
        assertEquals(0, code);
        assertTrue(out2.contains(expectedSelect()), out2);
        assertTrue(out2.contains("(2 rows)"), out2);
    }

    @Test
    void scriptModePersists() throws Exception {
        String dir = tmp.resolve("db").toString();
        Path s1 = tmp.resolve("s1.sql");
        Path s2 = tmp.resolve("s2.sql");
        Files.writeString(s1, "CREATE TABLE t (id INTEGER, v TEXT);\nINSERT INTO t VALUES (1,'a'),(2,'b');\n");
        Files.writeString(s2, "SELECT * FROM t;\n");
        run("", "--data", dir, s1.toString());
        assertEquals(0, code);
        String out = run("", "--data", dir, s2.toString());
        assertEquals(0, code);
        assertTrue(out.contains(expectedSelect()), out);
    }

    @Test
    void eofClosesEngine() throws Exception {
        String dir = tmp.resolve("db").toString();
        run("CREATE TABLE t (id INTEGER, v TEXT);\nINSERT INTO t VALUES (1,'a'),(2,'b');\n", "--data", dir);
        assertEquals(0, code);
        String out = run("SELECT * FROM t;\n", "--data", dir);
        assertEquals(0, code);
        assertTrue(out.contains(expectedSelect()), out);
    }

    @Test
    void statsPersistent() throws Exception {
        String out = run(".stats\n", "--data", tmp.resolve("db").toString());
        assertTrue(out.contains("lusql> buffer pool: capacity=64 "), out);
    }

    @Test
    void statsInMemory() throws Exception {
        String out = run(".stats\n");
        assertTrue(out.contains("lusql> buffer pool: none (in-memory storage)"), out);
    }

    @Test
    void helpListsStats() throws Exception {
        String out = run(".help\n");
        assertTrue(out.contains(".stats           show buffer pool statistics"), out);
        assertTrue(out.contains(".plan <select>   show query plan"), out);
    }

    @Test
    void usageErrors() throws Exception {
        String dir = tmp.resolve("db").toString();
        String out = run("", "--data");
        assertEquals(2, code);
        assertTrue(out.contains("usage: lusql [--data <dir>] [script.sql]"), out);
        run("", "--data", dir, "a", "b");
        assertEquals(2, code);
        run("", "a", "b");
        assertEquals(2, code);
    }

    @Test
    void missingScriptFile() throws Exception {
        String out = run("", "--data", tmp.resolve("db").toString(), tmp.resolve("nope.sql").toString());
        assertEquals(1, code);
        assertTrue(out.contains("error: cannot read file: "), out);
    }

    @Test
    void corruptCatalog() throws Exception {
        Path dir = tmp.resolve("corrupt");
        try (Engine e = Engine.open(dir, 4)) {
            e.execute("CREATE TABLE t (a INTEGER)");
        }
        Path file = dir.resolve(CatalogFile.FILE_NAME);
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length / 2] ^= 0x55;
        Files.write(file, bytes);
        String out = run("", "--data", dir.toString());
        assertEquals(1, code);
        assertTrue(out.contains("error: cannot open database: corrupt catalog file: "), out);
    }
}
