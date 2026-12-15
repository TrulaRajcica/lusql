package com.algebra.lusql;

import static com.algebra.lusql.JoinTierGoldenTest.normalize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.StatementSplitter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class IndexTierGoldenTest {
    private static final String SQL = "src/test/sql/index_tier.sql";
    private static final String OUT = "src/test/sql/index_tier.out";

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void scriptRunnerMatchesGolden() throws Exception {
        String script = read(SQL);
        String golden = read(OUT);
        assertEquals(normalize(golden).strip(),
                normalize(ScriptRunner.runScript(new Engine(), script)).strip());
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
        assertEquals(normalize(golden).strip(), normalize(actual).strip());
    }

    @Test
    void coverage() throws Exception {
        String script = read(SQL);
        int hash = 0;
        int btree = 0;
        int plans = 0;
        for (String piece : StatementSplitter.split(script)) {
            StringBuilder code = new StringBuilder();
            for (String line : piece.split("\n")) {
                if (!line.strip().startsWith("--")) {
                    code.append(line).append('\n');
                }
            }
            String t = code.toString().strip();
            if (t.startsWith(".plan")) {
                plans++;
            }
            if (t.startsWith("CREATE INDEX") && t.endsWith("USING HASH")) {
                hash++;
            }
            if (t.startsWith("CREATE INDEX") && t.endsWith("USING BTREE")) {
                btree++;
            }
        }
        assertTrue(hash >= 2, "HASH indexes: " + hash);
        assertTrue(btree >= 1, "BTREE indexes: " + btree);
        assertTrue(plans >= 8, ".plan statements: " + plans);

        String golden = read(OUT);
        for (String bad : new String[] {"internal error", "stale index entry", "not supported yet"}) {
            assertFalse(golden.contains(bad), "golden must not contain: " + bad);
        }
        for (String s : new String[] {
                "IndexScan(users, idx_users_id, id = 1000)",
                "IndexScan(users, idx_users_age, age >= 30)",
                "IndexScan(users, idx_users_age, age = 30)",
                "IndexScan(users, idx_users_age, age >= 20 AND age <= 40)",
                "IndexLookup(cities, idx_cities_id, id = ?)",
                "error: index already exists: idx_users_id",
                "error: no such column: ",
                "expected USING but found",
                "expected HASH or BTREE but found GIN",
                "(0 rows)"}) {
            assertTrue(golden.contains(s), "golden lacks: " + s);
        }
        long seqScans = golden.lines().filter(l -> l.equals("   └─ SeqScan(users)")).count();
        assertTrue(seqScans >= 3, "SeqScan lines: " + seqScans);
        long errors = golden.lines().filter(l -> l.startsWith("error: ")).count();
        assertTrue(errors >= 5, "errors: " + errors);
    }
}
