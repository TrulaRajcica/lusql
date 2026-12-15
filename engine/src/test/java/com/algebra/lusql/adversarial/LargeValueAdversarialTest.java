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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-805 (D): vrijednosti izvan Long cachea (-128..127) i rubovi long raspona. Svaka vrijednost iz
 * VALUES dolazi iz zasebne naredbe (ili nakon reloada iz dekodiranih bajtova), pa bi svaka usporedba
 * po referenci (==) umjesto equals/compareTo dala krive retke.
 */
class LargeValueAdversarialTest {

    @TempDir
    Path tmp;

    private static final long MAX = Long.MAX_VALUE;
    private static final long MIN = Long.MIN_VALUE;

    /** v: id INTEGER, k BIGINT, t TEXT. k po id-u: indeks 0 se ne koristi. */
    private static final Long[] V_K = {null, 127L, 128L, -128L, -129L, 1000L, 100000L, MAX, MIN, 128L, 100000L, null};

    private static final List<String> V_DDL = List.of("CREATE TABLE v (id INTEGER, k BIGINT, t TEXT)");
    private static final List<String> V_DML = List.of(
            "INSERT INTO v VALUES (1, 127, 'r1')",
            "INSERT INTO v VALUES (2, 128, 'r2')",
            "INSERT INTO v VALUES (3, -128, 'r3')",
            "INSERT INTO v VALUES (4, -129, 'r4')",
            "INSERT INTO v VALUES (5, 1000, 'r5'), (6, 100000, 'r6')",
            "INSERT INTO v VALUES (7, 9223372036854775807, 'r7'), (8, -9223372036854775808, 'r8')",
            "INSERT INTO v VALUES (9, 128, 'r9')",
            "INSERT INTO v VALUES (10, 100000, 'r10')",
            "INSERT INTO v VALUES (11, NULL, 'r11')");

    private static final long[] VALUES = {127, 128, -128, -129, 1000, 100000, MAX, MIN};

    // ------------------------------------------------------------------ = i <>

    @Test
    void equalityAndInequalityOnLargeValues() {
        metamorphic(tmp, V_DDL, List.of(key("v", "k")), V_DML, (e, cfg) -> {
            // ručno: duplikati izvan cachea
            assertIds(e, "SELECT id FROM v WHERE k = 128", 2, 9);
            assertIds(e, "SELECT id FROM v WHERE k = 100000", 6, 10);
            assertIds(e, "SELECT id FROM v WHERE k <> 128", 1, 3, 4, 5, 6, 7, 8, 10);
            assertIds(e, "SELECT id FROM v WHERE k = 127", 1);
            assertIds(e, "SELECT id FROM v WHERE k = -129", 4);
            for (long absent : new long[] {129, -127, 0, 999, MAX - 1, MIN + 1}) {
                assertIds(e, "SELECT id FROM v WHERE k = " + absent);
            }
            // svaka vrijednost: = (oba smjera), <> i NOT (=); NULL red (11) nikad
            for (long x : VALUES) {
                long[] eq = idsWhere(k -> k == x);
                long[] ne = idsWhere(k -> k != x);
                assertIds(e, "SELECT id FROM v WHERE k = " + x, eq);
                assertIds(e, "SELECT id FROM v WHERE " + x + " = k", eq);
                assertIds(e, "SELECT id FROM v WHERE k <> " + x, ne);
                assertIds(e, "SELECT id FROM v WHERE NOT (k = " + x + ")", ne);
                if (cfg.indexed()) {
                    assertEquals("Project\n└─ IndexScan(v, " + eqIndex(cfg, "v", "k") + ", k = " + x + ")",
                            e.explain("SELECT id FROM v WHERE k = " + x));
                }
            }
            // širina stupca = duljina najdulje ćelije: 19 znakova za MAX, 20 za MIN
            assertEquals("k\n" + "-".repeat(19) + "\n9223372036854775807\n(1 row)",
                    e.execute("SELECT k FROM v WHERE id = 7").render());
            assertEquals("k\n" + "-".repeat(20) + "\n-9223372036854775808\n(1 row)",
                    e.execute("SELECT k FROM v WHERE k = -9223372036854775808").render());
        });
    }

    // ------------------------------------------------------------------ rasponi

    @Test
    void rangesOverLargeValues() {
        metamorphic(tmp, V_DDL, List.of(key("v", "k")), V_DML, (e, cfg) -> {
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN 127 AND 128", 1, 2, 9);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN -129 AND -128", 3, 4);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN 128 AND 100000", 2, 5, 6, 9, 10);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN -9223372036854775808 AND -129", 4, 8);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN 100000 AND 9223372036854775807", 6, 7, 10);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN -9223372036854775808 AND 9223372036854775807",
                    1, 2, 3, 4, 5, 6, 7, 8, 9, 10);
            assertIds(e, "SELECT id FROM v WHERE k BETWEEN 128 AND 127");
            assertIds(e, "SELECT id FROM v WHERE k > 127 AND k < 1000", 2, 9);
            assertIds(e, "SELECT id FROM v WHERE k >= -128 AND k <= 127", 1, 3);
            assertIds(e, "SELECT id FROM v WHERE k < -128", 4, 8);
            assertIds(e, "SELECT id FROM v WHERE k > 100000", 7);
            assertIds(e, "SELECT id FROM v WHERE k >= 9223372036854775807", 7);
            assertIds(e, "SELECT id FROM v WHERE k <= -9223372036854775808", 8);
            assertIds(e, "SELECT id FROM v WHERE k > 9223372036854775807");
            assertIds(e, "SELECT id FROM v WHERE k < -9223372036854775808");
            assertIds(e, "SELECT id FROM v WHERE -128 > k", 4, 8);
            assertIds(e, "SELECT id FROM v WHERE 128 <= k", 2, 5, 6, 7, 9, 10);
            assertIds(e, "SELECT id FROM v WHERE NOT (k BETWEEN -128 AND 128)", 4, 5, 6, 7, 8, 10);
            if (cfg == Cfg.BTREE || cfg == Cfg.RELOAD_INDEXED) {
                assertEquals("Project\n└─ IndexScan(v, b_v_k, k >= 127 AND k <= 128)",
                        e.explain("SELECT id FROM v WHERE k BETWEEN 127 AND 128"));
                assertEquals("Project\n└─ IndexScan(v, b_v_k, k >= -9223372036854775808 AND k <= -129)",
                        e.explain("SELECT id FROM v WHERE k BETWEEN -9223372036854775808 AND -129"));
            } else {
                assertEquals("Project\n└─ Filter\n   └─ SeqScan(v)",
                        e.explain("SELECT id FROM v WHERE k BETWEEN 127 AND 128"));
            }
        });
    }

    // ------------------------------------------------------------------ JOIN

    @Test
    void joinsOnLargeKeysWithNestedLoopAndIndexNestedLoop() {
        List<String> ddl = new ArrayList<>(V_DDL);
        ddl.add("CREATE TABLE u (uid INTEGER, k BIGINT)");
        ddl.add("CREATE TABLE s (sid INTEGER, k BIGINT)");
        List<String> dml = new ArrayList<>(V_DML);
        dml.add("INSERT INTO u VALUES (1, 128), (2, 1000), (3, -9223372036854775808)");
        dml.add("INSERT INTO u VALUES (4, 9223372036854775807), (5, 129), (6, NULL), (7, -129)");
        dml.add("INSERT INTO u VALUES (8, 100000)");
        dml.add("INSERT INTO u VALUES (9, 128), (10, -128), (11, 127), (12, 0)");
        dml.add("INSERT INTO s VALUES (1, 100000), (2, -9223372036854775808)");
        dml.add("INSERT INTO s VALUES (3, 128)");

        metamorphic(tmp, ddl, List.of(key("v", "k"), key("u", "k"), key("s", "k")), dml, (e, cfg) -> {
            List<String> uv = List.of("uid", "id");
            Object[][] uvPairs = {
                r(1, 2), r(1, 9), r(2, 5), r(3, 8), r(4, 7), r(7, 4),
                r(8, 6), r(8, 10), r(9, 2), r(9, 9), r(10, 3), r(11, 1)};
            String q1 = "SELECT u.uid, v.id FROM u JOIN v ON u.k = v.k";
            String q2 = "SELECT u.uid, v.id FROM v JOIN u ON v.k = u.k";
            assertRows(e, q1, uv, uvPairs);
            assertRows(e, q2, uv, uvPairs);
            // u (12) je vanjska, v (11) unutarnja
            assertJoinLookup(e, cfg, q1, "v");
            assertJoinLookup(e, cfg, q2, "v");

            String q3 = "SELECT v.id, s.sid FROM v JOIN s ON v.k = s.k";
            assertRows(e, q3, List.of("id", "sid"), r(2, 3), r(9, 3), r(6, 1), r(10, 1), r(8, 2));
            assertJoinLookup(e, cfg, q3, "s");

            String q4 = "SELECT u.uid, v.id, s.sid FROM u JOIN v ON u.k = v.k JOIN s ON s.k = v.k";
            assertRows(e, q4, List.of("uid", "id", "sid"),
                    r(1, 2, 3), r(1, 9, 3), r(3, 8, 2), r(8, 6, 1), r(8, 10, 1), r(9, 2, 3), r(9, 9, 3));
            assertJoinLookup(e, cfg, q4, "v");
            assertJoinLookup(e, cfg, q4, "s");

            assertRows(e, "SELECT u.uid, v.id FROM u JOIN v ON u.k = v.k WHERE v.k > 127 AND v.k < 100001", uv,
                    r(1, 2), r(1, 9), r(2, 5), r(8, 6), r(8, 10), r(9, 2), r(9, 9));
            assertRows(e, "SELECT u.uid, v.id FROM u JOIN v ON u.k = v.k AND v.k = 9223372036854775807", uv,
                    r(4, 7));

            if (cfg == Cfg.RELOAD || cfg == Cfg.RELOAD_INDEXED) {
                long evictions = e.bufferPool().orElseThrow().evictions();
                assertTrue(evictions > 0, "pool of 2 pages must evict: " + e.stats());
                assertTrue(e.bufferPool().orElseThrow().maxResidentCount() <= 2, e.stats());
            }
        });
    }

    private static void assertJoinLookup(Engine e, Cfg cfg, String sql, String inner) {
        String plan = e.explain(sql);
        if (cfg.indexed()) {
            assertTrue(plan.contains("IndexNestedLoopJoin"), plan);
            assertTrue(plan.contains("IndexLookup(" + inner + ", " + eqIndex(cfg, inner, "k") + ", k = ?)"), plan);
        } else {
            assertFalse(plan.contains("IndexNestedLoopJoin"), plan);
            assertTrue(plan.contains("NestedLoopJoin"), plan);
        }
    }

    // ------------------------------------------------------------------ UPDATE / DELETE po ključu

    @Test
    void updateAndDeleteByLargeKey() {
        metamorphic(tmp, V_DDL, List.of(key("v", "k")), V_DML, (e, cfg) -> {
            mutateByLargeKeys(e);
            assertFinalState(e);
        });
    }

    @Test
    void mutationsByLargeKeySurviveSecondReload() {
        Path dir = tmp.resolve("mutate-db");
        try (Engine e = Engine.open(dir, 2)) {
            for (String sql : V_DDL) {
                e.execute(sql);
            }
            e.execute("CREATE INDEX v_h ON v(k) USING HASH");
            e.execute("CREATE INDEX v_b ON v(k) USING BTREE");
            for (String sql : V_DML) {
                e.execute(sql);
            }
        }
        try (Engine e = Engine.open(dir, 2)) {
            mutateByLargeKeys(e);
            assertFinalState(e);
        }
        try (Engine e = Engine.open(dir, 2)) {
            assertFinalState(e);
            assertEquals("Project\n└─ IndexScan(v, v_h, k = -9223372036854775808)",
                    e.explain("SELECT id FROM v WHERE k = -9223372036854775808"));
            assertEquals("Project\n└─ IndexScan(v, v_b, k > 128)", e.explain("SELECT id FROM v WHERE k > 128"));
        }
    }

    private static void mutateByLargeKeys(Engine e) {
        assertEquals("2 rows updated", e.execute("UPDATE v SET t = 'x' WHERE k = 128").render());
        assertIds(e, "SELECT id FROM v WHERE t = 'x'", 2, 9);
        assertEquals("2 rows updated", e.execute("UPDATE v SET k = 129 WHERE k = 128").render());
        assertIds(e, "SELECT id FROM v WHERE k = 128");
        assertIds(e, "SELECT id FROM v WHERE k = 129", 2, 9);
        assertEquals("1 row updated",
                e.execute("UPDATE v SET k = -9223372036854775808 WHERE k = 9223372036854775807").render());
        assertIds(e, "SELECT id FROM v WHERE k = -9223372036854775808", 7, 8);
        assertIds(e, "SELECT id FROM v WHERE k = 9223372036854775807");
        assertEquals("2 rows deleted", e.execute("DELETE FROM v WHERE k = 100000").render());
        assertIds(e, "SELECT id FROM v WHERE k = 100000");
        assertIds(e, "SELECT id FROM v WHERE k BETWEEN 1000 AND 100000", 5);
        assertEquals("1 row deleted", e.execute("DELETE FROM v WHERE k = -129").render());
        assertEquals("1 row deleted", e.execute("DELETE FROM v WHERE k = 127").render());
        assertEquals("0 rows deleted", e.execute("DELETE FROM v WHERE k = 127").render());
        assertEquals("0 rows updated", e.execute("UPDATE v SET t = 'y' WHERE k = 100000").render());
        assertEquals("1 row updated", e.execute("UPDATE v SET k = 1000 WHERE k = -128").render());
        assertIds(e, "SELECT id FROM v WHERE k = 1000", 3, 5);
    }

    private static void assertFinalState(Engine e) {
        assertRows(e, "SELECT * FROM v", List.of("id", "k", "t"),
                r(2, 129, "x"), r(3, 1000, "r3"), r(5, 1000, "r5"), r(7, MIN, "r7"), r(8, MIN, "r8"),
                r(9, 129, "x"), r(11, null, "r11"));
        assertIds(e, "SELECT id FROM v WHERE k <> 1000", 2, 7, 8, 9);
        assertIds(e, "SELECT id FROM v WHERE k = 129", 2, 9);
        assertIds(e, "SELECT id FROM v WHERE k = -9223372036854775808", 7, 8);
        assertIds(e, "SELECT id FROM v WHERE k > 128", 2, 3, 5, 9);
        assertIds(e, "SELECT id FROM v WHERE k < -128", 7, 8);
        for (long gone : new long[] {127, 128, -128, -129, 100000, MAX}) {
            assertIds(e, "SELECT id FROM v WHERE k = " + gone);
        }
    }

    // ------------------------------------------------------------------ TEXT ključevi

    private static final String LONG_TEXT = "z".repeat(150) + "_end";

    @Test
    void equalTextKeysFromDifferentStatements() {
        List<String> ddl = List.of("CREATE TABLE txt (id INTEGER, name TEXT)", "CREATE TABLE txt2 (id INTEGER, name TEXT)");
        List<String> dml = List.of(
                "INSERT INTO txt VALUES (1, 'alpha')",
                "INSERT INTO txt VALUES (2, 'alpha')",
                "INSERT INTO txt VALUES (3, 'it''s'), (4, 'beta')",
                "INSERT INTO txt VALUES (5, 'it''s')",
                "INSERT INTO txt VALUES (6, '" + LONG_TEXT + "')",
                "INSERT INTO txt VALUES (7, '" + LONG_TEXT + "')",
                "INSERT INTO txt VALUES (8, 'Alpha'), (9, NULL)",
                "INSERT INTO txt2 VALUES (100, 'alpha'), (101, 'it''s')",
                "INSERT INTO txt2 VALUES (102, '" + LONG_TEXT + "'), (103, 'ALPHA'), (104, NULL)");
        metamorphic(tmp, ddl, List.of(key("txt", "name"), key("txt2", "name")), dml, (e, cfg) -> {
            assertIds(e, "SELECT id FROM txt WHERE name = 'alpha'", 1, 2);
            assertIds(e, "SELECT id FROM txt WHERE name = 'it''s'", 3, 5);
            assertIds(e, "SELECT id FROM txt WHERE name = '" + LONG_TEXT + "'", 6, 7);
            assertIds(e, "SELECT id FROM txt WHERE name = 'Alpha'", 8);
            assertIds(e, "SELECT id FROM txt WHERE name = 'ALPHA'");
            assertIds(e, "SELECT id FROM txt WHERE name <> 'alpha'", 3, 4, 5, 6, 7, 8);
            assertIds(e, "SELECT id FROM txt WHERE name BETWEEN 'alpha' AND 'beta'", 1, 2, 4);
            assertRows(e, "SELECT name FROM txt WHERE id = 3", List.of("name"), r("it's"));
            if (cfg.indexed()) {
                assertEquals("Project\n└─ IndexScan(txt, " + eqIndex(cfg, "txt", "name") + ", name = 'it''s')",
                        e.explain("SELECT id FROM txt WHERE name = 'it''s'"));
            }

            String join = "SELECT txt.id, txt2.id FROM txt JOIN txt2 ON txt.name = txt2.name";
            List<String> ids = List.of("id", "id");
            assertRows(e, join, ids, r(1, 100), r(2, 100), r(3, 101), r(5, 101), r(6, 102), r(7, 102));
            String plan = e.explain(join);
            if (cfg.indexed()) {
                assertTrue(plan.contains("IndexLookup(txt2, " + eqIndex(cfg, "txt2", "name") + ", name = ?)"), plan);
            } else {
                assertFalse(plan.contains("IndexNestedLoopJoin"), plan);
            }

            assertEquals("2 rows updated", e.execute("UPDATE txt SET name = 'gamma' WHERE name = 'alpha'").render());
            assertIds(e, "SELECT id FROM txt WHERE name = 'gamma'", 1, 2);
            assertIds(e, "SELECT id FROM txt WHERE name = 'alpha'");
            assertEquals("2 rows deleted", e.execute("DELETE FROM txt WHERE name = '" + LONG_TEXT + "'").render());
            assertIds(e, "SELECT id FROM txt WHERE name = '" + LONG_TEXT + "'");
            assertRows(e, join, ids, r(3, 101), r(5, 101));
        });
    }

    // ------------------------------------------------------------------ model za petlje

    private interface KeyPredicate {
        boolean test(long k);
    }

    /** id-ovi redova tablice v čiji ne-NULL k zadovoljava predikat (NULL red nikad ne prolazi). */
    private static long[] idsWhere(KeyPredicate p) {
        List<Long> out = new ArrayList<>();
        for (int id = 1; id < V_K.length; id++) {
            Long k = V_K[id];
            if (k != null && p.test(k.longValue())) {
                out.add((long) id);
            }
        }
        long[] arr = new long[out.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = out.get(i);
        }
        return arr;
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
