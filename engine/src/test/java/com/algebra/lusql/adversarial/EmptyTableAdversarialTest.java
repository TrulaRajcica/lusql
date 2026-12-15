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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-805 (A): prazne tablice kroz Engine fasadu. Očekivanja su izvedena ručno iz semantike
 * (Result.render: zaglavlje, separator, "(N rows)"; WHERE propušta samo TRUE; inner join s praznim
 * izvorom je prazan) i provjeravaju se u svim metamorfnim konfiguracijama.
 */
class EmptyTableAdversarialTest {

    @TempDir
    Path tmp;

    // ------------------------------------------------------------------ SELECT / WHERE

    @Test
    void selectStarOnEmptyTableRendersHeaderSeparatorAndZeroRows() {
        metamorphic(tmp,
                List.of("CREATE TABLE t (id INTEGER, name TEXT, flag BOOLEAN)"),
                List.of(key("t", "id"), key("t", "name")),
                List.of(),
                (e, cfg) -> {
                    assertEquals("id | name | flag\n---+------+-----\n(0 rows)",
                            e.execute("SELECT * FROM t").render());
                    assertEquals("name\n----\n(0 rows)", e.execute("SELECT name FROM t").render());
                    assertEquals("flag | id\n-----+---\n(0 rows)", e.execute("SELECT flag, id FROM t").render());
                    assertEquals("id | name | flag\n---+------+-----\n(0 rows)\n",
                            ScriptRunner.runScript(e, "SELECT * FROM t;"));
                    Result r = e.execute("SELECT * FROM t");
                    assertEquals(Result.Kind.ROWS, r.kind());
                    assertEquals(0, r.count());
                    assertEquals(List.of("id", "name", "flag"), r.columns());
                });
    }

    @Test
    void whereOverEmptyTableReturnsNothingForEveryShape() {
        metamorphic(tmp,
                List.of("CREATE TABLE t (id INTEGER, name TEXT)"),
                List.of(key("t", "id")),
                List.of(),
                (e, cfg) -> {
                    for (String w : List.of("id = 1", "id <> 1", "id > 0", "id <= 0", "id BETWEEN 1 AND 10",
                            "id IS NULL", "id IS NOT NULL", "NOT (id = 1)", "TRUE", "NOT FALSE",
                            "name = 'x' OR id = 1", "id = NULL", "1 = id")) {
                        assertEquals("id | name\n---+-----\n(0 rows)",
                                e.execute("SELECT * FROM t WHERE " + w).render(), w);
                    }
                    String eq = e.explain("SELECT * FROM t WHERE id = 1");
                    if (cfg.indexed()) {
                        assertEquals("Project\n└─ IndexScan(t, " + eqIndex(cfg, "t", "id") + ", id = 1)", eq);
                    } else {
                        assertEquals("Project\n└─ Filter\n   └─ SeqScan(t)", eq);
                    }
                });
    }

    // ------------------------------------------------------------------ UPDATE / DELETE

    @Test
    void updateAndDeleteOnEmptyTableReportZeroRows() {
        metamorphic(tmp,
                List.of("CREATE TABLE t (id INTEGER, name TEXT)"),
                List.of(key("t", "id")),
                List.of(),
                (e, cfg) -> {
                    assertEquals("0 rows updated", e.execute("UPDATE t SET name = 'x'").render());
                    assertEquals("0 rows updated", e.execute("UPDATE t SET name = 'x' WHERE id = 1").render());
                    assertEquals("0 rows updated", e.execute("UPDATE t SET id = 5 WHERE id IS NULL").render());
                    assertEquals("0 rows deleted", e.execute("DELETE FROM t WHERE id = 1").render());
                    assertEquals("0 rows deleted", e.execute("DELETE FROM t WHERE id IS NULL").render());
                    assertEquals("0 rows deleted", e.execute("DELETE FROM t").render());
                    assertEquals(Result.Kind.DELETED, e.execute("DELETE FROM t").kind());
                    assertRows(e, "SELECT * FROM t", List.of("id", "name"));
                });
    }

    // ------------------------------------------------------------------ JOIN

    private static final List<String> JOIN_DDL = List.of(
            "CREATE TABLE full1 (id INTEGER, v TEXT)",
            "CREATE TABLE full2 (id INTEGER, w TEXT)",
            "CREATE TABLE empty1 (id INTEGER, u TEXT)",
            "CREATE TABLE empty2 (id INTEGER, q TEXT)");

    private static final List<String> JOIN_DML = List.of(
            "INSERT INTO full1 VALUES (1, 'a'), (2, 'b'), (NULL, 'n')",
            "INSERT INTO full2 VALUES (1, 'x'), (2, 'y')",
            "INSERT INTO full2 VALUES (2, 'z')");

    @Test
    void joinsWithAnEmptySourceReturnZeroRowsWithAndWithoutIndexes() {
        metamorphic(tmp, JOIN_DDL,
                List.of(key("full1", "id"), key("full2", "id"), key("empty1", "id"), key("empty2", "id")),
                JOIN_DML,
                (e, cfg) -> {
                    // kontrola: join nad nepraznim tablicama radi u ovoj konfiguraciji
                    assertRows(e, "SELECT full1.v, full2.w FROM full1 JOIN full2 ON full1.id = full2.id",
                            List.of("v", "w"), r("a", "x"), r("b", "y"), r("b", "z"));

                    // prazna FROM tablica (logički vanjska); fizički je manja pa ide unutra
                    String q1 = "SELECT * FROM empty1 JOIN full1 ON empty1.id = full1.id";
                    assertRows(e, q1, List.of("id", "u", "id", "v"));
                    assertJoinPlan(e, cfg, q1, "empty1");

                    // prazna unutarnja tablica
                    String q2 = "SELECT * FROM full1 JOIN empty1 ON full1.id = empty1.id";
                    assertRows(e, q2, List.of("id", "v", "id", "u"));
                    assertJoinPlan(e, cfg, q2, "empty1");

                    // obje prazne: izjednačen broj redova -> FROM tablica je fizički vanjska (prazna vanjska)
                    String q3 = "SELECT * FROM empty1 JOIN empty2 ON empty1.id = empty2.id";
                    assertRows(e, q3, List.of("id", "u", "id", "q"));
                    assertJoinPlan(e, cfg, q3, "empty2");
                    assertTrue(e.explain(q3).contains("SeqScan(empty1)"), e.explain(q3));

                    // 3-way: prazna srednja, prva i zadnja tablica
                    String q4 = "SELECT * FROM full1 JOIN empty1 ON full1.id = empty1.id"
                            + " JOIN full2 ON empty1.id = full2.id";
                    assertRows(e, q4, List.of("id", "v", "id", "u", "id", "w"));
                    assertJoinPlan(e, cfg, q4, "empty1");
                    String q5 = "SELECT * FROM empty1 JOIN full1 ON empty1.id = full1.id"
                            + " JOIN full2 ON full1.id = full2.id";
                    assertRows(e, q5, List.of("id", "u", "id", "v", "id", "w"));
                    assertJoinPlan(e, cfg, q5, "empty1");
                    String q6 = "SELECT full1.v, full2.w, empty1.u FROM full1 JOIN full2 ON full1.id = full2.id"
                            + " JOIN empty1 ON full2.id = empty1.id";
                    assertRows(e, q6, List.of("v", "w", "u"));
                    assertJoinPlan(e, cfg, q6, "empty1");
                    String q7 = "SELECT * FROM full1 JOIN empty1 ON full1.id = empty1.id"
                            + " JOIN empty2 ON empty1.id = empty2.id WHERE full1.id IS NULL OR TRUE";
                    assertEquals("(0 rows)", lastLine(e.execute(q7).render()));
                });
    }

    /** U indeksnim konfiguracijama join na praznu stranu ide kroz IndexLookup; inače samo NestedLoopJoin. */
    private static void assertJoinPlan(Engine e, Cfg cfg, String sql, String emptyInner) {
        String plan = e.explain(sql);
        if (cfg.indexed()) {
            assertTrue(plan.contains("IndexNestedLoopJoin"), plan);
            assertTrue(plan.contains("IndexLookup(" + emptyInner + ", " + eqIndex(cfg, emptyInner, "id")
                    + ", id = ?)"), plan);
        } else {
            assertFalse(plan.contains("IndexNestedLoopJoin"), plan);
            assertTrue(plan.contains("NestedLoopJoin"), plan);
        }
    }

    // ------------------------------------------------------------------ CREATE INDEX nad praznom tablicom

    @Test
    void indexCreatedOnEmptyTableFindsLaterInserts() {
        for (String kind : List.of("HASH", "BTREE")) {
            Engine e = new Engine();
            e.execute("CREATE TABLE t (id INTEGER, name TEXT)");
            assertEquals("OK", e.execute("CREATE INDEX ix ON t(id) USING " + kind).render());
            assertEquals("Project\n└─ IndexScan(t, ix, id = 1000)", e.explain("SELECT * FROM t WHERE id = 1000"));
            assertRows(e, "SELECT * FROM t WHERE id = 1000", List.of("id", "name"));
            assertEquals("3 rows inserted", e.execute("INSERT INTO t VALUES (1000, 'x'), (5, 'y'), (NULL, 'n')").render());
            assertEquals("1 row inserted", e.execute("INSERT INTO t VALUES (1000, 'z')").render());
            assertEquals("Project\n└─ IndexScan(t, ix, id = 1000)", e.explain("SELECT * FROM t WHERE id = 1000"));
            assertRows(e, "SELECT * FROM t WHERE id = 1000", List.of("id", "name"), r(1000, "x"), r(1000, "z"));
            assertRows(e, "SELECT name FROM t WHERE id = 5", List.of("name"), r("y"));
            assertRows(e, "SELECT name FROM t WHERE id = 6", List.of("name"));
            if (kind.equals("BTREE")) {
                assertEquals("Project\n└─ IndexScan(t, ix, id >= 1000)", e.explain("SELECT * FROM t WHERE id >= 1000"));
                assertRows(e, "SELECT name FROM t WHERE id >= 1000", List.of("name"), r("x"), r("z"));
                assertRows(e, "SELECT name FROM t WHERE id < 1000", List.of("name"), r("y"));
            }
        }
    }

    @Test
    void emptyTableAndItsIndexesSurviveCloseAndOpen() {
        Path dir = tmp.resolve("empty-db");
        try (Engine e = Engine.open(dir, 2)) {
            e.execute("CREATE TABLE t (id INTEGER, name TEXT)");
            e.execute("CREATE INDEX t_h ON t(id) USING HASH");
            e.execute("CREATE INDEX t_b ON t(name) USING BTREE");
        }
        try (Engine e = Engine.open(dir, 2)) {
            assertEquals(List.of("t"), e.tableNames());
            assertEquals("CREATE TABLE t (id INTEGER, name TEXT);", e.schemaSql("t"));
            assertEquals("id | name\n---+-----\n(0 rows)", e.execute("SELECT * FROM t").render());
            assertEquals("Project\n└─ IndexScan(t, t_h, id = 7)", e.explain("SELECT * FROM t WHERE id = 7"));
            assertEquals("Project\n└─ IndexScan(t, t_b, name >= 'a')", e.explain("SELECT * FROM t WHERE name >= 'a'"));
            assertEquals("id | name\n---+-----\n(0 rows)", e.execute("SELECT * FROM t WHERE id = 7").render());
            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("CREATE INDEX t_h ON t(name) USING BTREE"));
            assertEquals("index already exists: t_h", ex.getMessage());
            assertEquals("0 rows deleted", e.execute("DELETE FROM t WHERE id = 7").render());
            e.execute("INSERT INTO t VALUES (7, 'abc'), (8, NULL)");
        }
        try (Engine e = Engine.open(dir, 2)) {
            assertEquals("Project\n└─ IndexScan(t, t_h, id = 7)", e.explain("SELECT * FROM t WHERE id = 7"));
            assertRows(e, "SELECT * FROM t WHERE id = 7", List.of("id", "name"), r(7, "abc"));
            assertRows(e, "SELECT id FROM t WHERE name >= 'a'", List.of("id"), r(7));
            assertRows(e, "SELECT id FROM t WHERE name IS NULL", List.of("id"), r(8));
        }
    }

    // ------------------------------------------------------------------ DELETE svih redova

    @Test
    void deleteAllRowsThenSelectAndPlan() {
        metamorphic(tmp,
                List.of("CREATE TABLE t (id INTEGER, name TEXT)"),
                List.of(key("t", "id")),
                List.of("INSERT INTO t VALUES (1, 'a'), (2, 'b')", "INSERT INTO t VALUES (1000, 'c'), (NULL, 'd')"),
                (e, cfg) -> {
                    assertEquals("4 rows deleted", e.execute("DELETE FROM t").render());
                    assertEquals("id | name\n---+-----\n(0 rows)", e.execute("SELECT * FROM t").render());
                    assertRows(e, "SELECT * FROM t WHERE id = 1000", List.of("id", "name"));
                    assertRows(e, "SELECT * FROM t WHERE id IS NULL", List.of("id", "name"));
                    String plan = cfg.indexed()
                            ? "Project\n└─ IndexScan(t, " + eqIndex(cfg, "t", "id") + ", id = 1000)"
                            : "Project\n└─ Filter\n   └─ SeqScan(t)";
                    assertEquals("id | name\n---+-----\n(0 rows)\n" + plan + "\n",
                            ScriptRunner.runScript(e, "SELECT * FROM t WHERE id = 1000;\n"
                                    + ".plan SELECT * FROM t WHERE id = 1000;\n"));
                    assertEquals("0 rows deleted", e.execute("DELETE FROM t").render());
                    assertEquals("0 rows updated", e.execute("UPDATE t SET name = 'z' WHERE id = 1000").render());

                    // ponovno umetnut ključ se nalazi točno jednom (nema zaostalih unosa indeksa)
                    assertEquals("1 row inserted", e.execute("INSERT INTO t VALUES (1000, 'again')").render());
                    assertRows(e, "SELECT * FROM t WHERE id = 1000", List.of("id", "name"), r(1000, "again"));
                    assertEquals("1 row updated", e.execute("UPDATE t SET name = 'upd' WHERE id = 1000").render());
                    assertRows(e, "SELECT * FROM t", List.of("id", "name"), r(1000, "upd"));
                    assertRows(e, "SELECT * FROM t WHERE id = 1", List.of("id", "name"));
                });
    }

    // ------------------------------------------------------------------ ALTER ADD COLUMN

    @Test
    void alterAddColumnOnEmptyTable() {
        metamorphic(tmp,
                List.of("CREATE TABLE t (id INTEGER)", "ALTER TABLE t ADD COLUMN note TEXT"),
                List.of(key("t", "id")),
                List.of(),
                (e, cfg) -> {
                    assertEquals("CREATE TABLE t (id INTEGER, note TEXT);", e.schemaSql("t"));
                    assertEquals("id | note\n---+-----\n(0 rows)", e.execute("SELECT * FROM t").render());
                    assertEquals("OK", e.execute("ALTER TABLE t ADD COLUMN flag BOOLEAN").render());
                    assertEquals("id | note | flag\n---+------+-----\n(0 rows)", e.execute("SELECT * FROM t").render());
                    assertError(e, "ALTER TABLE t ADD COLUMN x INTEGER NOT NULL",
                            "invalid schema: added column x must be nullable");
                    assertError(e, "ALTER TABLE t ADD COLUMN note TEXT", "duplicate column: note");
                    assertEquals("CREATE TABLE t (id INTEGER, note TEXT, flag BOOLEAN);", e.schemaSql("t"));
                    assertError(e, "INSERT INTO t VALUES (1)", "value count mismatch: expected 3 values, got 1");
                    assertEquals("1 row inserted", e.execute("INSERT INTO t VALUES (1, 'n', TRUE)").render());
                    assertEquals("1 row inserted", e.execute("INSERT INTO t (id) VALUES (2)").render());
                    assertRows(e, "SELECT * FROM t WHERE id = 2", List.of("id", "note", "flag"), r(2, null, null));
                    assertRows(e, "SELECT id FROM t WHERE note IS NULL", List.of("id"), r(2));
                    assertRows(e, "SELECT id FROM t WHERE flag", List.of("id"), r(1));
                    if (cfg.indexed()) {
                        assertEquals("Project\n└─ IndexScan(t, " + eqIndex(cfg, "t", "id") + ", id = 2)",
                                e.explain("SELECT * FROM t WHERE id = 2"));
                    }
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

    static void assertError(Engine e, String sql, String message) {
        SqlException ex = assertThrows(SqlException.class, () -> e.execute(sql), sql);
        assertEquals(message, ex.getMessage(), sql);
    }

    private static String lastLine(String s) {
        return s.substring(s.lastIndexOf('\n') + 1);
    }
}
