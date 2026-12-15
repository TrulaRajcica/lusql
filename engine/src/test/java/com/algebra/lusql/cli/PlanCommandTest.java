package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.executor.NestedLoopJoin;
import com.algebra.lusql.executor.Project;
import com.algebra.lusql.executor.SeqScan;
import com.algebra.lusql.planner.PlanPrinter;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.StorageEngine;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlanCommandTest {

    private static final String FIXTURE =
            "CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER);\n"
            + "CREATE TABLE cities(id INTEGER, name TEXT);\n"
            + "CREATE TABLE orders(id INTEGER, user_id INTEGER, total INTEGER);\n"
            + "INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL);\n"
            + "INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka');\n"
            + "INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5);\n";

    private static Engine engine() {
        Engine e = new Engine();
        for (String s : FIXTURE.split(";\n")) {
            e.execute(s);
        }
        e.execute("CREATE INDEX idx_users_id ON users(id) USING HASH");
        e.execute("CREATE INDEX idx_users_age ON users(age) USING BTREE");
        return e;
    }

    private static List<String> repl(Engine e, String input) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        new Repl(new BufferedReader(new StringReader(input)), ps, e).run();
        ps.flush();
        return Arrays.asList(bos.toString(StandardCharsets.UTF_8).split("\\R"));
    }

    @Test
    void printerRendersTree() {
        StorageEngine st = new InMemoryStorage(new Catalog());
        assertEquals("Project\n└─ NestedLoopJoin\n   ├─ SeqScan(a)\n   └─ SeqScan(b)",
                PlanPrinter.render(new Project(
                        new NestedLoopJoin(new SeqScan(st, "a"), new SeqScan(st, "b"), null), new int[] {0})));
        assertEquals("NestedLoopJoin\n├─ NestedLoopJoin\n│  ├─ SeqScan(a)\n│  └─ SeqScan(b)\n└─ SeqScan(c)",
                PlanPrinter.render(new NestedLoopJoin(
                        new NestedLoopJoin(new SeqScan(st, "a"), new SeqScan(st, "b"), null),
                        new SeqScan(st, "c"), null)));
    }

    @Test
    void explainPlans() {
        Engine e = engine();
        String before = e.execute("SELECT * FROM users").render();
        String idx = "Project\n└─ IndexScan(users, idx_users_id, id = 1000)";
        assertEquals(idx, e.explain("SELECT * FROM users WHERE id = 1000"));
        assertEquals(idx, e.explain("SELECT * FROM users WHERE id = 1000;"));
        assertEquals("Project\n└─ IndexScan(users, idx_users_age, age >= 20 AND age <= 40)",
                e.explain("SELECT * FROM users WHERE age BETWEEN 20 AND 40"));
        String seq = "Project\n└─ Filter\n   └─ SeqScan(users)";
        assertEquals(seq, e.explain("SELECT name FROM users WHERE name = 'Ada'"));
        assertEquals(seq, e.explain("SELECT * FROM users WHERE id > 2"));
        assertEquals("Project\n└─ Project\n   └─ NestedLoopJoin\n      ├─ SeqScan(users)\n      └─ SeqScan(cities)",
                e.explain("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id"));

        assertEquals("plan is only available for SELECT",
                assertThrows(SqlException.class, () -> e.explain("DELETE FROM users")).getMessage());
        assertEquals("no such table: nope",
                assertThrows(SqlException.class, () -> e.explain("SELECT * FROM nope")).getMessage());
        assertTrue(assertThrows(SqlException.class, () -> e.explain("SELEC x")).getMessage()
                .startsWith("parse error at line 1, column 1:"));
        assertEquals(before, e.execute("SELECT * FROM users").render());
    }

    @Test
    void replPlan() throws IOException {
        List<String> out = repl(engine(), String.join("\n",
                ".plan SELECT * FROM users WHERE id = 1000;",
                ".plan",
                ".plan DELETE FROM users",
                ".help") + "\n");
        assertTrue(out.contains("lusql> Project"), out.toString());
        assertTrue(out.contains("└─ IndexScan(users, idx_users_id, id = 1000)"), out.toString());
        assertTrue(out.contains("lusql> error: usage: .plan <select>"), out.toString());
        assertTrue(out.contains("lusql> error: plan is only available for SELECT"), out.toString());
        assertTrue(out.contains(".plan <select>   show query plan"), out.toString());
    }

    @Test
    void scriptPlan() {
        String res = ScriptRunner.runScript(new Engine(), FIXTURE
                + "CREATE INDEX idx_users_id ON users(id) USING HASH;\n-- plan\n"
                + ".plan SELECT * FROM users WHERE id = 1000;\n"
                + "SELECT name FROM users WHERE id = 1000;\n.plan;\n");
        int p = res.indexOf("Project\n└─ IndexScan(users, idx_users_id, id = 1000)\n");
        assertTrue(p >= 0, res);
        int z = res.indexOf("Zoe", p);
        assertTrue(z > p, res);
        assertTrue(res.indexOf("error: usage: .plan <select>", z) > z, res);
    }

    @Test
    void mainRunsPlan(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("s.sql");
        Files.writeString(f, FIXTURE + "CREATE INDEX idx_users_id ON users(id) USING HASH;\n"
                + ".plan SELECT * FROM users WHERE id = 1000;\n", StandardCharsets.UTF_8);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        assertEquals(0, Main.run(new String[] {f.toString()}, System.in, ps));
        assertTrue(bos.toString(StandardCharsets.UTF_8).contains("└─ IndexScan("));
    }
}
