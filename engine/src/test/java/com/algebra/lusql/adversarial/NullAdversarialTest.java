package com.algebra.lusql.adversarial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.executor.Result;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-805 (B): trovrijednosna logika u svakom operatoru. Svaki očekivani skup id-ova izveden je ručno
 * iz Kleeneovih tablica (NULL u usporedbi = UNKNOWN, NOT UNKNOWN = UNKNOWN, FALSE AND x = FALSE,
 * TRUE OR x = TRUE) i pravila da WHERE/ON propuštaju red samo na točno TRUE.
 */
class NullAdversarialTest {

    @TempDir
    Path tmp;

    /** n: id, a, b. Redovi: 1 (NULL,5), 2 (5,NULL), 3 (NULL,NULL), 4 (5,5), 5 (7,3). */
    private static final List<String> N_DDL = List.of("CREATE TABLE n (id INTEGER, a INTEGER, b INTEGER)");
    private static final List<String> N_DML = List.of(
            "INSERT INTO n VALUES (1, NULL, 5), (2, 5, NULL)",
            "INSERT INTO n VALUES (3, NULL, NULL), (4, 5, 5)",
            "INSERT INTO n VALUES (5, 7, 3)");
    private static final List<Key> N_KEYS = List.of(key("n", "a"), key("n", "b"));

    private static final String[] OPS = {"=", "<>", "<", "<=", ">", ">="};

    // ------------------------------------------------------------------ usporedbe

    @Test
    void everyComparisonWithNullOperandReturnsNoRowEvenUnderNot() {
        // a op 5: a=5 (redovi 2, 4), a=7 (red 5); redovi 1 i 3 (a NULL) nikad.
        long[][] colVsValue = {{2, 4}, {5}, {}, {2, 4}, {5}, {2, 4, 5}};
        long[][] notColVsValue = {{5}, {2, 4}, {2, 4, 5}, {5}, {2, 4}, {}};
        // 5 op a
        long[][] valueVsCol = {{2, 4}, {5}, {5}, {2, 4, 5}, {}, {2, 4}};
        long[][] notValueVsCol = {{5}, {2, 4}, {2, 4}, {}, {2, 4, 5}, {5}};
        // a op b: samo redovi 4 (5,5) i 5 (7,3) imaju oba operanda
        long[][] colVsCol = {{4}, {5}, {}, {4}, {5}, {4, 5}};
        long[][] notColVsCol = {{5}, {4}, {4, 5}, {5}, {4}, {}};

        metamorphic(tmp, N_DDL, N_KEYS, N_DML, (e, cfg) -> {
            for (int i = 0; i < OPS.length; i++) {
                String op = OPS[i];
                assertIds(e, "SELECT id FROM n WHERE a " + op + " 5", colVsValue[i]);
                assertIds(e, "SELECT id FROM n WHERE NOT (a " + op + " 5)", notColVsValue[i]);
                assertIds(e, "SELECT id FROM n WHERE 5 " + op + " a", valueVsCol[i]);
                assertIds(e, "SELECT id FROM n WHERE NOT (5 " + op + " a)", notValueVsCol[i]);
                assertIds(e, "SELECT id FROM n WHERE a " + op + " b", colVsCol[i]);
                assertIds(e, "SELECT id FROM n WHERE NOT (a " + op + " b)", notColVsCol[i]);
                // vrijednost/stupac protiv literala NULL i NULL protiv NULL: nikad, ni pod NOT
                for (String form : List.of("a " + op + " NULL", "NULL " + op + " a", "5 " + op + " NULL",
                        "NULL " + op + " 5", "NULL " + op + " NULL", "b " + op + " NULL")) {
                    assertIds(e, "SELECT id FROM n WHERE " + form);
                    assertIds(e, "SELECT id FROM n WHERE NOT (" + form + ")");
                }
            }
            // stupac NULL protiv stupca NULL (red 3) i NULL protiv vrijednosti (redovi 1, 2)
            assertIds(e, "SELECT id FROM n WHERE (a = b) IS NULL", 1, 2, 3);
            assertIds(e, "SELECT id FROM n WHERE (a = b) IS NOT NULL", 4, 5);
            assertIds(e, "SELECT id FROM n WHERE (a = 5) IS NULL", 1, 3);
            assertIds(e, "SELECT id FROM n WHERE a IS NULL", 1, 3);
            assertIds(e, "SELECT id FROM n WHERE a IS NOT NULL", 2, 4, 5);
            assertIds(e, "SELECT id FROM n WHERE NOT (a IS NULL)", 2, 4, 5);

            if (cfg.indexed()) {
                assertEquals("Project\n└─ IndexScan(n, " + eqIndex(cfg, "n", "a") + ", a = 5)",
                        e.explain("SELECT id FROM n WHERE a = 5"));
                assertEquals("Project\n└─ IndexScan(n, " + eqIndex(cfg, "n", "a") + ", a = 5)",
                        e.explain("SELECT id FROM n WHERE 5 = a"));
            }
            if (cfg == Cfg.BTREE || cfg == Cfg.RELOAD_INDEXED) {
                assertEquals("Project\n└─ IndexScan(n, b_n_a, a >= 5)", e.explain("SELECT id FROM n WHERE a >= 5"));
                assertEquals("Project\n└─ IndexScan(n, b_n_a, a < 5)", e.explain("SELECT id FROM n WHERE 5 > a"));
            }
        });
    }

    // ------------------------------------------------------------------ Kleene AND / OR / NOT / IS NULL

    @Test
    void kleeneTruthTablesOverAllNineBooleanCombinations() {
        // id: 1 (T,T) 2 (T,F) 3 (T,N) 4 (F,T) 5 (F,F) 6 (F,N) 7 (N,T) 8 (N,F) 9 (N,N)
        Map<String, long[]> expected = new LinkedHashMap<>();
        expected.put("p AND q", new long[] {1});
        expected.put("p OR q", new long[] {1, 2, 3, 4, 7});
        expected.put("NOT p", new long[] {4, 5, 6});
        expected.put("NOT (p AND q)", new long[] {2, 4, 5, 6, 8});
        expected.put("NOT (p OR q)", new long[] {5});
        expected.put("p IS NULL", new long[] {7, 8, 9});
        expected.put("p IS NOT NULL", new long[] {1, 2, 3, 4, 5, 6});
        expected.put("(p OR q) IS NULL", new long[] {6, 8, 9});
        expected.put("(p AND q) IS NULL", new long[] {3, 7, 9});
        expected.put("NOT (p AND q) IS NULL", new long[] {1, 2, 4, 5, 6, 8});
        expected.put("p", new long[] {1, 2, 3});
        expected.put("NOT NOT p", new long[] {1, 2, 3});
        expected.put("NOT p AND NOT q", new long[] {5});
        expected.put("NOT p OR NOT q", new long[] {2, 4, 5, 6, 8});
        expected.put("p AND q OR NOT p AND NOT q", new long[] {1, 5});
        expected.put("p OR q IS NULL", new long[] {1, 2, 3, 6, 9});
        expected.put("q IS NULL AND NOT p", new long[] {6});
        expected.put("p = q", new long[] {1, 5});
        expected.put("p <> q", new long[] {2, 4});
        expected.put("p = TRUE", new long[] {1, 2, 3});
        expected.put("p = TRUE OR q = TRUE", new long[] {1, 2, 3, 4, 7});
        expected.put("p > FALSE", new long[] {1, 2, 3});
        expected.put("p >= FALSE", new long[] {1, 2, 3, 4, 5, 6});
        expected.put("p < TRUE", new long[] {4, 5, 6});
        expected.put("p = NULL", new long[] {});
        // literali
        expected.put("TRUE", new long[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
        expected.put("FALSE", new long[] {});
        expected.put("NULL", new long[] {});
        expected.put("NOT NULL", new long[] {});
        expected.put("NULL IS NULL", new long[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
        expected.put("NULL OR TRUE", new long[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
        expected.put("NULL OR FALSE", new long[] {});
        expected.put("NULL AND TRUE", new long[] {});
        expected.put("NULL AND FALSE", new long[] {});
        expected.put("NOT (NULL AND FALSE)", new long[] {1, 2, 3, 4, 5, 6, 7, 8, 9});
        expected.put("NOT (NULL OR TRUE)", new long[] {});

        metamorphic(tmp,
                List.of("CREATE TABLE k (id INTEGER, p BOOLEAN, q BOOLEAN)"),
                List.of(key("k", "p"), key("k", "q")),
                List.of("INSERT INTO k VALUES (1, TRUE, TRUE), (2, TRUE, FALSE), (3, TRUE, NULL)",
                        "INSERT INTO k VALUES (4, FALSE, TRUE), (5, FALSE, FALSE), (6, FALSE, NULL)",
                        "INSERT INTO k VALUES (7, NULL, TRUE), (8, NULL, FALSE), (9, NULL, NULL)"),
                (e, cfg) -> {
                    for (Map.Entry<String, long[]> en : expected.entrySet()) {
                        assertIds(e, "SELECT id FROM k WHERE " + en.getKey(), en.getValue());
                    }
                    assertRows(e, "SELECT * FROM k WHERE p IS NULL", List.of("id", "p", "q"),
                            r(7, null, true), r(8, null, false), r(9, null, null));
                    assertEquals("id | p     | q\n---+-------+-----\n6  | FALSE | NULL\n(1 row)",
                            e.execute("SELECT * FROM k WHERE q IS NULL AND NOT p").render());
                    if (cfg.indexed()) {
                        assertEquals("Project\n└─ IndexScan(k, " + eqIndex(cfg, "k", "p") + ", p = TRUE)",
                                e.explain("SELECT id FROM k WHERE p = TRUE"));
                    }
                });
    }

    // ------------------------------------------------------------------ BETWEEN

    @Test
    void betweenWithNullBoundNeverReturnsRows() {
        metamorphic(tmp, N_DDL, N_KEYS, N_DML, (e, cfg) -> {
            assertIds(e, "SELECT id FROM n WHERE a BETWEEN NULL AND 10");
            assertIds(e, "SELECT id FROM n WHERE a BETWEEN 0 AND NULL");
            assertIds(e, "SELECT id FROM n WHERE a BETWEEN NULL AND NULL");
            assertIds(e, "SELECT id FROM n WHERE NULL BETWEEN 0 AND 10");
            assertIds(e, "SELECT id FROM n WHERE NOT (a BETWEEN NULL AND 10)");
            // UNKNOWN AND FALSE = FALSE, pa NOT daje TRUE samo kad je poznata granica prekršena
            assertIds(e, "SELECT id FROM n WHERE NOT (a BETWEEN NULL AND 6)", 5);
            assertIds(e, "SELECT id FROM n WHERE NOT (a BETWEEN 6 AND NULL)", 2, 4);
            assertIds(e, "SELECT id FROM n WHERE (a BETWEEN NULL AND 10) IS NULL", 1, 2, 3, 4, 5);
            assertIds(e, "SELECT id FROM n WHERE a BETWEEN 5 AND 7", 2, 4, 5);
            assertIds(e, "SELECT id FROM n WHERE a BETWEEN b AND 10", 4, 5);
            assertIds(e, "SELECT id FROM n WHERE 5 BETWEEN a AND b", 4);
            if (cfg == Cfg.BTREE || cfg == Cfg.RELOAD_INDEXED) {
                assertEquals("Project\n└─ Filter\n   └─ IndexScan(n, b_n_a, a <= 10)",
                        e.explain("SELECT id FROM n WHERE a BETWEEN NULL AND 10"));
            }
        });
    }

    // ------------------------------------------------------------------ JOIN

    @Test
    void nullNeverJoinsInNestedLoopOrIndexNestedLoop() {
        List<String> cols = List.of("id", "id");
        metamorphic(tmp,
                List.of("CREATE TABLE l (id INTEGER, k INTEGER)", "CREATE TABLE r (id INTEGER, k INTEGER)"),
                List.of(key("l", "k"), key("r", "k")),
                List.of("INSERT INTO l VALUES (1, NULL), (2, 5)", "INSERT INTO l VALUES (3, NULL), (4, 1000)",
                        "INSERT INTO r VALUES (10, NULL), (20, 5)", "INSERT INTO r VALUES (30, 1000)"),
                (e, cfg) -> {
                    String eq = "SELECT l.id, r.id FROM l JOIN r ON l.k = r.k";
                    assertRows(e, eq, cols, r(2, 20), r(4, 30));
                    String rev = "SELECT l.id, r.id FROM r JOIN l ON r.k = l.k";
                    assertRows(e, rev, cols, r(2, 20), r(4, 30));
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON l.k = r.k AND l.k IS NULL", cols);
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON l.k = r.k WHERE l.k IS NULL", cols);
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON l.k = r.k WHERE NOT (l.k = 5)", cols, r(4, 30));
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON l.k <> r.k", cols, r(2, 30), r(4, 20));
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON l.k = NULL", cols);
                    assertRows(e, "SELECT l.id, r.id FROM l JOIN r ON NULL = r.k", cols);
                    // NULL se spaja samo izričitim IS NULL
                    String orNull = "SELECT l.id, r.id FROM l JOIN r ON l.k = r.k OR (l.k IS NULL AND r.k IS NULL)";
                    assertRows(e, orNull, cols, r(2, 20), r(4, 30), r(1, 10), r(3, 10));
                    assertFalse(e.explain(orNull).contains("IndexNestedLoopJoin"), e.explain(orNull));

                    for (String sql : List.of(eq, rev)) {
                        String plan = e.explain(sql);
                        if (cfg.indexed()) {
                            // l ima više redova -> vanjska; lookup ide u r
                            assertTrue(plan.contains("IndexNestedLoopJoin"), plan);
                            assertTrue(plan.contains("IndexLookup(r, " + eqIndex(cfg, "r", "k") + ", k = ?)"), plan);
                        } else {
                            assertFalse(plan.contains("IndexNestedLoopJoin"), plan);
                            assertTrue(plan.contains("NestedLoopJoin"), plan);
                        }
                    }
                });
    }

    // ------------------------------------------------------------------ = NULL kroz indeks

    @Test
    void equalsNullWithIndexReturnsZeroRows() {
        metamorphic(tmp, N_DDL, N_KEYS, N_DML, (e, cfg) -> {
            assertEquals("id | a | b\n---+---+--\n(0 rows)", e.execute("SELECT * FROM n WHERE a = NULL").render());
            assertEquals("Project\n└─ Filter\n   └─ SeqScan(n)", e.explain("SELECT * FROM n WHERE a = NULL"));
            assertEquals("id | a | b\n---+---+--\n(0 rows)",
                    e.execute("SELECT * FROM n WHERE a = 5 AND b = NULL").render());
            assertEquals("id | a | b\n---+---+--\n(0 rows)",
                    e.execute("SELECT * FROM n WHERE b = NULL AND a = 5").render());
            assertRows(e, "SELECT * FROM n WHERE a >= 5 AND a = NULL", List.of("id", "a", "b"));
            // kontrola: bez NULL uvjeta indeks nalazi redove
            assertRows(e, "SELECT * FROM n WHERE a = 5", List.of("id", "a", "b"), r(2, 5, null), r(4, 5, 5));
            if (cfg.indexed()) {
                String scan = "IndexScan(n, " + eqIndex(cfg, "n", "a") + ", a = 5)";
                assertEquals("Project\n└─ Filter\n   └─ " + scan, e.explain("SELECT * FROM n WHERE a = 5 AND b = NULL"));
                assertEquals("Project\n└─ Filter\n   └─ " + scan, e.explain("SELECT * FROM n WHERE b = NULL AND a = 5"));
            }
            if (cfg == Cfg.BTREE || cfg == Cfg.RELOAD_INDEXED) {
                assertEquals("Project\n└─ Filter\n   └─ IndexScan(n, b_n_a, a >= 5)",
                        e.explain("SELECT * FROM n WHERE a >= 5 AND a = NULL"));
            }
        });
    }

    // ------------------------------------------------------------------ UPDATE / DELETE s <>

    @Test
    void updateAndDeleteWithNotEqualLeaveNullRowsAlone() {
        List<String> all = List.of("id", "a", "b");
        metamorphic(tmp, N_DDL, N_KEYS, N_DML, (e, cfg) -> {
            assertEquals("1 row updated", e.execute("UPDATE n SET a = 6 WHERE a <> 5").render());
            assertIds(e, "SELECT id FROM n WHERE a = 6", 5);
            assertIds(e, "SELECT id FROM n WHERE a = 7");
            assertEquals("1 row updated", e.execute("UPDATE n SET b = 100 WHERE a <> 5").render());
            assertRows(e, "SELECT * FROM n", all,
                    r(1, null, 5), r(2, 5, null), r(3, null, null), r(4, 5, 5), r(5, 6, 100));
            assertEquals("1 row deleted", e.execute("DELETE FROM n WHERE a <> 5").render());
            assertEquals("0 rows deleted", e.execute("DELETE FROM n WHERE a <> 5").render());
            assertEquals("0 rows updated", e.execute("UPDATE n SET b = 0 WHERE a = NULL").render());
            assertEquals("0 rows deleted", e.execute("DELETE FROM n WHERE NOT (a = 5)").render());
            assertEquals("2 rows updated", e.execute("UPDATE n SET b = 0 WHERE NOT (a <> 5)").render());
            assertRows(e, "SELECT * FROM n", all, r(1, null, 5), r(2, 5, 0), r(3, null, null), r(4, 5, 0));
            assertIds(e, "SELECT id FROM n WHERE b = 0", 2, 4);
            assertIds(e, "SELECT id FROM n WHERE b = 100");
            assertEquals("2 rows deleted", e.execute("DELETE FROM n WHERE a IS NULL").render());
            assertRows(e, "SELECT * FROM n", all, r(2, 5, 0), r(4, 5, 0));
            assertIds(e, "SELECT id FROM n WHERE a = 5", 2, 4);
            assertIds(e, "SELECT id FROM n WHERE b IS NULL");
        });
    }

    // ------------------------------------------------------------------ = NULL OR IS NULL

    @Test
    void equalsNullOrIsNullReturnsNullRows() {
        metamorphic(tmp, N_DDL, N_KEYS, N_DML, (e, cfg) -> {
            assertIds(e, "SELECT id FROM n WHERE a = NULL OR a IS NULL", 1, 3);
            assertIds(e, "SELECT id FROM n WHERE a IS NULL OR a = NULL", 1, 3);
            assertIds(e, "SELECT id FROM n WHERE a = NULL OR a = 5", 2, 4);
            assertIds(e, "SELECT id FROM n WHERE a IS NULL OR a = 7", 1, 3, 5);
            assertIds(e, "SELECT id FROM n WHERE a = NULL AND a IS NULL");
            assertIds(e, "SELECT id FROM n WHERE NOT (a = NULL) OR a IS NULL", 1, 3);
            assertIds(e, "SELECT id FROM n WHERE a IS NULL AND b IS NULL", 3);
            assertRows(e, "SELECT a, b FROM n WHERE a = NULL OR a IS NULL", List.of("a", "b"),
                    r(null, 5), r(null, null));
        });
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
