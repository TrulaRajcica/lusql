package com.algebra.lusql.adversarial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.executor.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-805 (C): pravila koercije. INTEGER i BIGINT su međusobno usporedivi (oba nositelj Long), sve
 * ostalo je "type mismatch" iz ExpressionBinder/Analyzer (lijevi operand se provjerava prvi, prva
 * greška pobjeđuje). TEXT se uređuje leksikografski. Neuspjela naredba ne mijenja ni podatke ni catalog.
 */
class CoercionAdversarialTest {

    @TempDir
    Path tmp;

    // ------------------------------------------------------------------ INTEGER <-> BIGINT

    /** m: a INTEGER, g BIGINT, s TEXT, f BOOLEAN. */
    private static final List<String> M_DDL = List.of("CREATE TABLE m (a INTEGER, g BIGINT, s TEXT, f BOOLEAN)");
    private static final List<String> M_DML = List.of(
            "INSERT INTO m VALUES (1, 1, '1', TRUE), (2, 3, '10', FALSE)",
            "INSERT INTO m VALUES (3, 3, '9', NULL)",
            "INSERT INTO m VALUES (4, 9223372036854775807, 'abc', TRUE), (NULL, 2, NULL, NULL)");

    @Test
    void integerAndBigintCompareInBothDirections() {
        List<String> ag = List.of("a", "g");
        metamorphic(tmp, M_DDL, List.of(key("m", "a"), key("m", "g")), M_DML, (e, cfg) -> {
            assertIds(e, "SELECT a FROM m WHERE a = g", 1, 3);
            assertIds(e, "SELECT a FROM m WHERE g = a", 1, 3);
            assertIds(e, "SELECT a FROM m WHERE a < g", 2, 4);
            assertIds(e, "SELECT a FROM m WHERE g > a", 2, 4);
            assertIds(e, "SELECT a FROM m WHERE a <> g", 2, 4);
            assertIds(e, "SELECT a FROM m WHERE g = 3", 2, 3);
            assertIds(e, "SELECT a FROM m WHERE 3 = g", 2, 3);
            assertIds(e, "SELECT a FROM m WHERE g >= 9223372036854775807", 4);
            assertIds(e, "SELECT a FROM m WHERE a = 3 AND g = 3", 3);
            assertRows(e, "SELECT a, g FROM m WHERE g = 2", ag, r(null, 2));
            assertRows(e, "SELECT a FROM m WHERE g BETWEEN 1 AND 3", List.of("a"),
                    r(1), r(2), r(3), new Object[] {null});
            if (cfg.indexed()) {
                String scan = "Project\n└─ IndexScan(m, " + eqIndex(cfg, "m", "g") + ", g = 3)";
                assertEquals(scan, e.explain("SELECT a FROM m WHERE g = 3"));
                assertEquals(scan, e.explain("SELECT a FROM m WHERE 3 = g"));
            }

            // INTEGER literal u BIGINT stupac (INSERT i UPDATE)
            assertEquals("1 row inserted", e.execute("INSERT INTO m (a, g) VALUES (5, 128)").render());
            assertEquals("1 row inserted",
                    e.execute("INSERT INTO m (g, a) VALUES (-9223372036854775808, 6)").render());
            assertRows(e, "SELECT a, g FROM m WHERE g = 128", ag, r(5, 128));
            assertRows(e, "SELECT a, g FROM m WHERE g = -9223372036854775808", ag, r(6, Long.MIN_VALUE));
            assertEquals("1 row updated", e.execute("UPDATE m SET g = 129 WHERE a = 5").render());
            assertRows(e, "SELECT a, g FROM m WHERE g = 129", ag, r(5, 129));
            assertRows(e, "SELECT a, g FROM m WHERE g = 128", ag);
            assertIds(e, "SELECT a FROM m WHERE a = g", 1, 3);
        });
    }

    @Test
    void joinOnIntegerColumnEqualsBigintColumn() {
        List<String> vw = List.of("v", "w");
        metamorphic(tmp,
                List.of("CREATE TABLE ti (id INTEGER, v TEXT)", "CREATE TABLE tb (id BIGINT, w TEXT)"),
                List.of(key("ti", "id"), key("tb", "id")),
                List.of("INSERT INTO ti VALUES (1, 'a'), (2, 'b'), (1000, 'c'), (NULL, 'n')",
                        "INSERT INTO tb VALUES (1, 'x'), (1000, 'y')",
                        "INSERT INTO tb VALUES (1000, 'z'), (5, 'q'), (NULL, 'm'), (128, 'k')"),
                (e, cfg) -> {
                    String q1 = "SELECT ti.v, tb.w FROM ti JOIN tb ON ti.id = tb.id";
                    String q2 = "SELECT ti.v, tb.w FROM tb JOIN ti ON tb.id = ti.id";
                    assertRows(e, q1, vw, r("a", "x"), r("c", "y"), r("c", "z"));
                    assertRows(e, q2, vw, r("a", "x"), r("c", "y"), r("c", "z"));
                    // tb (6 redova) je vanjska -> lookup u INTEGER indeks ključem iz BIGINT stupca
                    assertJoinLookup(e, cfg, q1, "ti");
                    assertJoinLookup(e, cfg, q2, "ti");

                    // ti postaje veća -> lookup u BIGINT indeks ključem iz INTEGER stupca
                    assertEquals("3 rows inserted",
                            e.execute("INSERT INTO ti VALUES (128, 'd'), (7, 'e'), (8, 'f')").render());
                    assertRows(e, q1, vw, r("a", "x"), r("c", "y"), r("c", "z"), r("d", "k"));
                    assertRows(e, q2, vw, r("a", "x"), r("c", "y"), r("c", "z"), r("d", "k"));
                    assertJoinLookup(e, cfg, q1, "tb");
                    assertJoinLookup(e, cfg, q2, "tb");
                });
    }

    private static void assertJoinLookup(Engine e, Cfg cfg, String sql, String inner) {
        String plan = e.explain(sql);
        if (cfg.indexed()) {
            assertTrue(plan.contains("IndexLookup(" + inner + ", " + eqIndex(cfg, inner, "id") + ", id = ?)"), plan);
        } else {
            assertFalse(plan.contains("IndexNestedLoopJoin"), plan);
            assertTrue(plan.contains("NestedLoopJoin"), plan);
        }
    }

    // ------------------------------------------------------------------ poruke grešaka

    /** c: a INTEGER, t TEXT, b BOOLEAN, g BIGINT; d: a INTEGER, s TEXT. */
    private static final List<String> C_DDL = List.of(
            "CREATE TABLE c (a INTEGER, t TEXT, b BOOLEAN, g BIGINT)",
            "CREATE TABLE d (a INTEGER, s TEXT)");
    private static final List<String> C_DML = List.of(
            "INSERT INTO c VALUES (1, 'x', TRUE, 10), (2, 'y', FALSE, NULL)",
            "INSERT INTO d VALUES (1, '1')");

    @Test
    void typeMismatchMessagesAreExactAndLeaveStateUnchanged() {
        Map<String, String> errors = new LinkedHashMap<>();
        String intText = "type mismatch: cannot compare INTEGER with TEXT";
        String textInt = "type mismatch: cannot compare TEXT with INTEGER";
        String boolExpectedInt = "type mismatch: expected BOOLEAN but got INTEGER";
        // usporedbe
        errors.put("SELECT * FROM c WHERE a = 'x'", intText);
        errors.put("SELECT * FROM c WHERE t = 1", textInt);
        errors.put("SELECT * FROM c WHERE 'x' = a", textInt);
        errors.put("SELECT * FROM c WHERE 1 = t", intText);
        errors.put("SELECT * FROM c WHERE a < '10'", intText);
        errors.put("SELECT * FROM c WHERE g = 'x'", "type mismatch: cannot compare BIGINT with TEXT");
        errors.put("SELECT * FROM c WHERE b = 1", "type mismatch: cannot compare BOOLEAN with INTEGER");
        errors.put("SELECT * FROM c WHERE a = TRUE", "type mismatch: cannot compare INTEGER with BOOLEAN");
        errors.put("SELECT * FROM c WHERE g = b", "type mismatch: cannot compare BIGINT with BOOLEAN");
        errors.put("SELECT * FROM c WHERE (a = 1) = 1", "type mismatch: cannot compare BOOLEAN with INTEGER");
        errors.put("SELECT * FROM c WHERE a BETWEEN 'a' AND 'z'", intText);
        errors.put("SELECT * FROM c WHERE a BETWEEN 1 AND 'z'", intText);
        errors.put("SELECT * FROM c WHERE a = 'x' AND t = 1", intText);
        errors.put("SELECT * FROM c WHERE a IS NULL AND t = 1", textInt);
        // WHERE mora biti BOOLEAN
        errors.put("SELECT * FROM c WHERE a", boolExpectedInt);
        errors.put("SELECT * FROM c WHERE t", "type mismatch: expected BOOLEAN but got TEXT");
        errors.put("SELECT * FROM c WHERE g", "type mismatch: expected BOOLEAN but got BIGINT");
        errors.put("SELECT * FROM c WHERE NOT a", boolExpectedInt);
        errors.put("SELECT * FROM c WHERE b AND a", boolExpectedInt);
        errors.put("SELECT * FROM c WHERE a OR b", boolExpectedInt);
        errors.put("SELECT * FROM c WHERE 1", boolExpectedInt);
        errors.put("SELECT * FROM c WHERE 'x'", "type mismatch: expected BOOLEAN but got TEXT");
        // JOIN ON
        errors.put("SELECT * FROM c JOIN d ON c.a = d.s", intText);
        errors.put("SELECT * FROM c JOIN d ON d.s = c.a", textInt);
        errors.put("SELECT * FROM c JOIN d ON c.a", boolExpectedInt);
        // INSERT / UPDATE vrijednosti
        errors.put("INSERT INTO c (a) VALUES ('1')", "type mismatch: column a is INTEGER but value is TEXT");
        errors.put("INSERT INTO c (t) VALUES (1)", "type mismatch: column t is TEXT but value is INTEGER");
        errors.put("INSERT INTO c (a) VALUES (TRUE)", "type mismatch: column a is INTEGER but value is BOOLEAN");
        errors.put("INSERT INTO c (b) VALUES (1)", "type mismatch: column b is BOOLEAN but value is INTEGER");
        errors.put("INSERT INTO c (b) VALUES ('TRUE')", "type mismatch: column b is BOOLEAN but value is TEXT");
        errors.put("INSERT INTO c (g) VALUES ('1')", "type mismatch: column g is BIGINT but value is TEXT");
        errors.put("INSERT INTO c VALUES (3, 'z', TRUE, 30), ('4', 'w', FALSE, 40)",
                "type mismatch: column a is INTEGER but value is TEXT");
        errors.put("UPDATE c SET a = 'x'", "type mismatch: column a is INTEGER but value is TEXT");
        errors.put("UPDATE c SET t = 'ok', a = FALSE WHERE a = 1",
                "type mismatch: column a is INTEGER but value is BOOLEAN");
        errors.put("UPDATE c SET t = 1 WHERE a = 1", "type mismatch: column t is TEXT but value is INTEGER");
        errors.put("UPDATE c SET t = 'ok' WHERE t = 1", textInt);
        errors.put("UPDATE c SET t = 'ok' WHERE a", boolExpectedInt);
        errors.put("DELETE FROM c WHERE a = 'x'", intText);
        errors.put("DELETE FROM c WHERE t", "type mismatch: expected BOOLEAN but got TEXT");

        metamorphic(tmp, C_DDL, List.of(key("c", "a"), key("d", "a")), C_DML, (e, cfg) -> {
            String before = snapshot(e);
            assertTrue(before.contains("[1, x, true, 10]") && before.contains("[2, y, false, null]"), before);
            for (Map.Entry<String, String> en : errors.entrySet()) {
                assertError(e, en.getKey(), en.getValue());
                assertEquals(before, snapshot(e), "state changed after: " + en.getKey());
            }
            // explain prijavljuje istu grešku analize
            SqlException ex = assertThrows(SqlException.class, () -> e.explain("SELECT * FROM c WHERE a = 'x'"));
            assertEquals(intText, ex.getMessage());
            // skripta: ista poruka s prefiksom "error: ", stanje nepromijenjeno
            assertEquals("error: type mismatch: column a is INTEGER but value is TEXT\n",
                    ScriptRunner.runScript(e, "INSERT INTO c (a) VALUES ('1');"));
            assertEquals(before, snapshot(e));
            // indeks i dalje nalazi iste redove
            assertRows(e, "SELECT t FROM c WHERE a = 1", List.of("t"), r("x"));
            if (cfg.indexed()) {
                assertEquals("Project\n└─ IndexScan(c, " + eqIndex(cfg, "c", "a") + ", a = 1)",
                        e.explain("SELECT t FROM c WHERE a = 1"));
            }
        });
    }

    @Test
    void failedStatementsLeaveDiskStateUnchangedAcrossReload() {
        Path dir = tmp.resolve("errors-db");
        String before;
        try (Engine e = Engine.open(dir, 2)) {
            for (String sql : C_DDL) {
                e.execute(sql);
            }
            e.execute("CREATE INDEX c_a ON c(a) USING HASH");
            for (String sql : C_DML) {
                e.execute(sql);
            }
            before = snapshot(e);
            assertError(e, "INSERT INTO c VALUES (3, 'z', TRUE, 30), ('4', 'w', FALSE, 40)",
                    "type mismatch: column a is INTEGER but value is TEXT");
            assertError(e, "UPDATE c SET a = 'x' WHERE a = 1", "type mismatch: column a is INTEGER but value is TEXT");
            assertError(e, "DELETE FROM c WHERE t = 1", "type mismatch: cannot compare TEXT with INTEGER");
            assertEquals(before, snapshot(e));
        }
        try (Engine e = Engine.open(dir, 2)) {
            assertEquals(before, snapshot(e));
            assertEquals("CREATE TABLE c (a INTEGER, t TEXT, b BOOLEAN, g BIGINT);", e.schemaSql("c"));
            assertRows(e, "SELECT t FROM c WHERE a = 1", List.of("t"), r("x"));
            assertRows(e, "SELECT t FROM c WHERE a = 3", List.of("t"));
            assertEquals("Project\n└─ IndexScan(c, c_a, a = 3)", e.explain("SELECT t FROM c WHERE a = 3"));
        }
    }

    // ------------------------------------------------------------------ WHERE TRUE / NULL

    @Test
    void whereTrueReturnsAllAndWhereNullReturnsNothing() {
        metamorphic(tmp, C_DDL, List.of(key("c", "a")), C_DML, (e, cfg) -> {
            assertIds(e, "SELECT a FROM c WHERE TRUE", 1, 2);
            assertIds(e, "SELECT a FROM c WHERE NOT FALSE", 1, 2);
            assertIds(e, "SELECT a FROM c WHERE NULL");
            assertIds(e, "SELECT a FROM c WHERE FALSE");
            assertIds(e, "SELECT a FROM c WHERE NOT NULL");
            assertIds(e, "SELECT a FROM c WHERE b", 1);
            assertIds(e, "SELECT a FROM c WHERE b IS NULL OR NULL");
            assertEquals("0 rows deleted", e.execute("DELETE FROM c WHERE NULL").render());
            assertEquals("0 rows updated", e.execute("UPDATE c SET t = 'q' WHERE NULL").render());
            assertEquals("0 rows deleted", e.execute("DELETE FROM c WHERE FALSE").render());
            assertEquals("2 rows updated", e.execute("UPDATE c SET t = 'q' WHERE TRUE").render());
            assertRows(e, "SELECT a, t FROM c", List.of("a", "t"), r(1, "q"), r(2, "q"));
            assertEquals("2 rows deleted", e.execute("DELETE FROM c WHERE TRUE").render());
            assertIds(e, "SELECT a FROM c WHERE TRUE");
        });
    }

    // ------------------------------------------------------------------ TEXT leksikografski

    @Test
    void textIsOrderedLexicographically() {
        metamorphic(tmp,
                List.of("CREATE TABLE w (id INTEGER, s TEXT)"),
                List.of(key("w", "s")),
                List.of("INSERT INTO w VALUES (1, '1'), (2, '10'), (3, '100')",
                        "INSERT INTO w VALUES (4, '2'), (5, '9'), (6, 'Z')",
                        "INSERT INTO w VALUES (7, 'a'), (8, 'b'), (9, NULL)"),
                (e, cfg) -> {
                    assertIds(e, "SELECT id FROM w WHERE '10' < '9'", 1, 2, 3, 4, 5, 6, 7, 8, 9);
                    assertIds(e, "SELECT id FROM w WHERE '9' < '10'");
                    assertIds(e, "SELECT id FROM w WHERE s < '9'", 1, 2, 3, 4);
                    assertIds(e, "SELECT id FROM w WHERE s > '9'", 6, 7, 8);
                    assertIds(e, "SELECT id FROM w WHERE s > '1' AND s < '2'", 2, 3);
                    assertIds(e, "SELECT id FROM w WHERE s BETWEEN '10' AND '9'", 2, 3, 4, 5);
                    assertIds(e, "SELECT id FROM w WHERE s >= 'Z'", 6, 7, 8);
                    assertIds(e, "SELECT id FROM w WHERE s < 'a'", 1, 2, 3, 4, 5, 6);
                    assertIds(e, "SELECT id FROM w WHERE s = '10'", 2);
                    assertIds(e, "SELECT id FROM w WHERE s < '10'", 1);
                    assertIds(e, "SELECT id FROM w WHERE s <= '10'", 1, 2);
                    assertIds(e, "SELECT id FROM w WHERE s > '10' AND s < '2'", 3);
                    assertIds(e, "SELECT id FROM w WHERE '9' > s", 1, 2, 3, 4);
                    if (cfg == Cfg.BTREE || cfg == Cfg.RELOAD_INDEXED) {
                        assertEquals("Project\n└─ IndexScan(w, b_w_s, s < '9')", e.explain("SELECT id FROM w WHERE s < '9'"));
                        assertEquals("Project\n└─ IndexScan(w, b_w_s, s >= '10' AND s <= '9')",
                                e.explain("SELECT id FROM w WHERE s BETWEEN '10' AND '9'"));
                    }
                    if (cfg.indexed()) {
                        assertEquals("Project\n└─ IndexScan(w, " + eqIndex(cfg, "w", "s") + ", s = '10')",
                                e.explain("SELECT id FROM w WHERE s = '10'"));
                    }
                });
    }

    /** Sortirani prikaz cataloga i sadržaja svih tablica (neovisan o redoslijedu redova). */
    private static String snapshot(Engine e) {
        StringBuilder sb = new StringBuilder(e.tableNames().toString()).append('\n');
        for (String t : e.tableNames()) {
            sb.append(e.schemaSql(t)).append('\n');
            List<String> rows = new ArrayList<>();
            for (Object[] row : e.execute("SELECT * FROM " + t).rows()) {
                rows.add(Arrays.asList(row).toString());
            }
            Collections.sort(rows);
            sb.append(rows).append('\n');
        }
        return sb.toString();
    }

    // ================================================================== metamorfni pomoćnik

    /**
     * NONE: bez indeksa. HASH: HASH indeksi prije podataka (održavanje). BTREE: BTREE indeksi nakon
     * podataka (backfill). RELOAD: Engine.open(dir, 2), close, ponovni open(dir, 2) bez indeksa.
     * RELOAD_INDEXED: isto, s HASH i BTREE indeksima koji se pri openu grade iz definicija.
     */
    enum Cfg {
        NONE, HASH, BTREE, RELOAD, RELOAD_INDEXED;

        boolean indexed() {
            return this == HASH || this == BTREE || this == RELOAD_INDEXED;
        }
    }

    @FunctionalInterface
    interface Check {
        void run(Engine e, Cfg cfg);
    }

    /** Ključni stupac nad kojim indeksne konfiguracije grade indeks. */
    record Key(String table, String column) {
    }

    static Key key(String table, String column) {
        return new Key(table, column);
    }

    static void metamorphic(Path tmp, List<String> ddl, List<Key> keys, List<String> dml, Check check) {
        for (Cfg cfg : Cfg.values()) {
            try {
                runIn(tmp, cfg, ddl, keys, dml, check);
            } catch (AssertionError | RuntimeException err) {
                throw new AssertionError("configuration " + cfg + ": " + err.getMessage(), err);
            }
        }
    }

    private static void runIn(Path tmp, Cfg cfg, List<String> ddl, List<Key> keys, List<String> dml,
            Check check) {
        switch (cfg) {
            case NONE, HASH, BTREE -> {
                Engine e = new Engine();
                execAll(e, ddl);
                if (cfg == Cfg.HASH) {
                    createIndexes(e, keys, "HASH");
                }
                execAll(e, dml);
                if (cfg == Cfg.BTREE) {
                    createIndexes(e, keys, "BTREE");
                }
                check.run(e, cfg);
            }
            case RELOAD, RELOAD_INDEXED -> {
                Path dir;
                try {
                    dir = Files.createTempDirectory(tmp, cfg.name().toLowerCase(Locale.ROOT));
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
                try (Engine e = Engine.open(dir, 2)) {
                    execAll(e, ddl);
                    if (cfg == Cfg.RELOAD_INDEXED) {
                        createIndexes(e, keys, "HASH");
                        createIndexes(e, keys, "BTREE");
                    }
                    execAll(e, dml);
                }
                try (Engine e = Engine.open(dir, 2)) {
                    check.run(e, cfg);
                }
            }
        }
    }

    private static void execAll(Engine e, List<String> sqls) {
        for (String sql : sqls) {
            e.execute(sql);
        }
    }

    private static void createIndexes(Engine e, List<Key> keys, String kind) {
        for (Key k : keys) {
            e.execute("CREATE INDEX " + indexName(kind, k.table(), k.column()) + " ON " + k.table()
                    + "(" + k.column() + ") USING " + kind);
        }
    }

    static String indexName(String kind, String table, String column) {
        return (kind.equals("HASH") ? "h_" : "b_") + table + "_" + column;
    }

    /** Indeks koji planer bira za jednakost: HASH ima prednost, pa je BTREE samo u BTREE konfiguraciji. */
    static String eqIndex(Cfg cfg, String table, String column) {
        return indexName(cfg == Cfg.BTREE ? "BTREE" : "HASH", table, column);
    }

    /** Očekivani red; Integer se pretvara u Long (nositelj INTEGER/BIGINT). */
    static Object[] r(Object... values) {
        Object[] out = values.clone();
        for (int i = 0; i < out.length; i++) {
            if (out[i] instanceof Integer n) {
                out[i] = Long.valueOf(n.longValue());
            }
        }
        return out;
    }

    static Map<List<Object>, Integer> bag(List<Object[]> rows) {
        Map<List<Object>, Integer> m = new HashMap<>();
        for (Object[] row : rows) {
            m.merge(Arrays.asList(row), 1, Integer::sum);
        }
        return m;
    }

    /** Rezultat SELECT-a kao multiskup redaka mora biti jednak očekivanom. */
    static void assertRows(Engine e, String sql, List<String> columns, Object[]... expected) {
        Result res = e.execute(sql);
        assertEquals(Result.Kind.ROWS, res.kind(), sql);
        assertEquals(columns, res.columns(), sql);
        assertEquals(expected.length, res.count(), sql);
        assertEquals(bag(new ArrayList<>(Arrays.asList(expected))), bag(res.rows()), sql);
    }

    /** Jednostupčani SELECT čiji multiskup vrijednosti mora biti točno ids. */
    static void assertIds(Engine e, String sql, long... ids) {
        Result res = e.execute(sql);
        assertEquals(Result.Kind.ROWS, res.kind(), sql);
        assertEquals(1, res.columns().size(), sql);
        List<Object[]> exp = new ArrayList<>();
        for (long id : ids) {
            exp.add(new Object[] {id});
        }
        assertEquals(bag(exp), bag(res.rows()), sql);
    }

    static void assertError(Engine e, String sql, String message) {
        SqlException ex = assertThrows(SqlException.class, () -> e.execute(sql), sql);
        assertEquals(message, ex.getMessage(), sql);
    }
}
