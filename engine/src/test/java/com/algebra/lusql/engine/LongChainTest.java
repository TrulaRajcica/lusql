package com.algebra.lusql.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Bool3;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.cli.Main;
import com.algebra.lusql.cli.Repl;
import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.parser.AstPrinter;
import com.algebra.lusql.parser.Parser;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Dugi lijevo-duboki lanci AND/OR (N = 20000) kroz AstPrinter, binder, planner, evaluator,
 * Java API, script mode i REPL. Svaka teška provjera ide u nit s ograničenim stogom, pa test
 * dokazuje iterativnu obradu neovisno o zadanom -Xss.
 */
class LongChainTest {

    private static final int N = 20000;
    private static final long SMALL_STACK = 512 * 1024;
    private static final long TINY_STACK = 128 * 1024;

    private static final String CREATE_T = "CREATE TABLE t (a INTEGER, b TEXT)";
    private static final String INSERT_T =
            "INSERT INTO t VALUES (1,'x'),(2,'x'),(3,'x'),(4,'x'),(5,'x'),(1000,'x'),(NULL,'x')";
    private static final Long[] T_A = {1L, 2L, 3L, 4L, 5L, 1000L, null};

    @FunctionalInterface
    interface Body {
        void run() throws Throwable;
    }

    /** Izvrši tijelo u zasebnoj niti sa zadanim stogom; Throwable iz niti se ponovno baca. */
    private static void onStack(long stackSize, Body body) throws Throwable {
        Throwable[] err = new Throwable[1];
        Thread t = new Thread(null, () -> {
            try {
                body.run();
            } catch (Throwable x) {
                err[0] = x;
            }
        }, "small-stack", stackSize);
        t.start();
        t.join();
        if (err[0] != null) {
            throw err[0];
        }
    }

    private static void smallStack(Body body) throws Throwable {
        onStack(SMALL_STACK, body);
    }

    // ------------------------------------------------------------- lanci

    /** 'a = 1 OR a = 2 ... OR a = n' */
    private static String orChain(String col, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) {
            if (i > 1) {
                sb.append(" OR ");
            }
            sb.append(col).append(" = ").append(i);
        }
        return sb.toString();
    }

    /** 'col <> 100001 AND ... AND col <> 100000+n' */
    private static String neChain(String col, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) {
            if (i > 1) {
                sb.append(" AND ");
            }
            sb.append(col).append(" <> ").append(100000 + i);
        }
        return sb.toString();
    }

    private static String groupText(int g) {
        return g % 2 == 1 ? "x" : "y";
    }

    /** 'a = 1 AND b = 'x' OR a = 2 AND b = 'y' OR ...' s ukupno n uvjeta (n/2 grupa). */
    private static String mixedChain(int n) {
        StringBuilder sb = new StringBuilder();
        for (int g = 1; g <= n / 2; g++) {
            if (g > 1) {
                sb.append(" OR ");
            }
            sb.append("a = ").append(g).append(" AND b = '").append(groupText(g)).append('\'');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- pomoćne

    private static Engine seeded() {
        Engine e = new Engine();
        assertEquals("OK", e.execute(CREATE_T).render());
        assertEquals("7 rows inserted", e.execute(INSERT_T).render());
        return e;
    }

    private static final Comparator<Long> NULLS_FIRST = Comparator.nullsFirst(Comparator.naturalOrder());

    /** Vrijednosti prvog stupca, sortirane (NULL prvi). */
    private static List<Long> firstColumnSorted(Result r) {
        List<Long> out = new ArrayList<>();
        for (Object[] row : r.rows()) {
            out.add((Long) row[0]);
        }
        out.sort(NULLS_FIRST);
        return out;
    }

    /** Parovi (stupac 0, stupac 1) kao "x|y", sortirani. */
    private static List<String> pairsSorted(Result r) {
        List<String> out = new ArrayList<>();
        for (Object[] row : r.rows()) {
            out.add(row[0] + "|" + row[1]);
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    private static List<String> snapshot(Engine e) {
        List<String> out = new ArrayList<>();
        for (Object[] row : e.execute("SELECT a, b FROM t").rows()) {
            out.add(row[0] + "|" + row[1]);
        }
        return out;
    }

    // ------------------------------------------------------------- (1) AstPrinter

    @Test
    void astPrinterLongOrChain() throws Throwable {
        String sql = orChain("a", N);
        StringBuilder exp = new StringBuilder();
        exp.append("(".repeat(N - 1)).append("(a = 1)");
        for (int i = 2; i <= N; i++) {
            exp.append(" OR (a = ").append(i).append("))");
        }
        String expected = exp.toString();
        smallStack(() -> assertEquals(expected, AstPrinter.print(Parser.parseExpression(sql))));
    }

    @Test
    void astPrinterSmallCasesUnchanged() {
        assertEquals("(a OR (b AND c))", AstPrinter.print(Parser.parseExpression("a OR b AND c")));
        assertEquals("((a AND b) OR c)", AstPrinter.print(Parser.parseExpression("a AND b OR c")));
        assertEquals("(NOT (a = 1))", AstPrinter.print(Parser.parseExpression("NOT a = 1")));
        assertEquals("((a IS NULL) AND (NOT (b IS NOT NULL)))",
                AstPrinter.print(Parser.parseExpression("a IS NULL AND NOT b IS NOT NULL")));
        assertEquals("(t.a = 'it''s')", AstPrinter.print(Parser.parseExpression("t.a = 'it''s'")));
        assertEquals("((a = 1) AND ((b = 2) OR (c = NULL)))",
                AstPrinter.print(Parser.parseExpression("a = 1 AND (b = 2 OR c = NULL)")));
    }

    // ------------------------------------------------------------- (2) Engine

    private static void checkSelects(Engine e, String orSql, String andSql, String mixedSql,
            List<Long> mixedExpected) throws Throwable {
        smallStack(() -> {
            assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 1000L), firstColumnSorted(e.execute(orSql)));
            assertEquals(List.of(4L, 5L, 1000L), firstColumnSorted(e.execute(andSql)));
            assertEquals(mixedExpected, firstColumnSorted(e.execute(mixedSql)));
            assertTrue(e.explain(andSql).contains("Filter"), "plan mora sadržavati Filter");
        });
    }

    /** Ručno izračunata trovrijednosna semantika mješovitog lanca nad redovima tablice t. */
    private static List<Long> mixedExpected(int n) {
        List<Long> out = new ArrayList<>();
        for (Long a : T_A) {
            Bool3 acc = null;
            for (int g = 1; g <= n / 2; g++) {
                Bool3 term = Values.eq(a, (long) g).and(Values.eq("x", groupText(g)));
                acc = acc == null ? term : acc.or(term);
            }
            if (acc.isTrue()) {
                out.add(a);
            }
        }
        out.sort(NULLS_FIRST);
        return out;
    }

    @Test
    void engineSelectUpdateDeleteWithAndWithoutIndex() throws Throwable {
        String orSql = "SELECT a FROM t WHERE " + orChain("a", N);
        String andSql = "SELECT a FROM t WHERE " + neChain("a", N) + " AND a > 3";
        String mixedSql = "SELECT a FROM t WHERE " + mixedChain(N);
        String updateSql = "UPDATE t SET b = 'hit' WHERE " + orChain("a", N);
        String deleteSql = "DELETE FROM t WHERE " + orChain("a", N);
        List<Long> mixed = mixedExpected(N);
        assertEquals(List.of(1L, 3L, 5L), mixed);

        for (boolean withIndex : new boolean[] {false, true}) {
            Engine e = seeded();
            if (withIndex) {
                assertEquals("OK", e.execute("CREATE INDEX ta ON t (a) USING BTREE").render());
            }
            checkSelects(e, orSql, andSql, mixedSql, mixed);
            smallStack(() -> {
                assertEquals("6 rows updated", e.execute(updateSql).render());
                assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 1000L),
                        firstColumnSorted(e.execute("SELECT a FROM t WHERE b = 'hit'")));
                assertEquals(Arrays.asList((Long) null),
                        firstColumnSorted(e.execute("SELECT a FROM t WHERE b = 'x'")));
                assertEquals("6 rows deleted", e.execute(deleteSql).render());
                assertEquals(Arrays.asList((Long) null), firstColumnSorted(e.execute("SELECT a FROM t")));
            });
        }
    }

    @Test
    void joinWithLongOnChain() throws Throwable {
        String onChain = "t.a = u.a AND " + neChain("u.a", N);
        String joinSql = "SELECT t.a, u.a FROM t JOIN u ON " + onChain;
        String joinSqlWhere = "SELECT t.a FROM t JOIN u ON " + onChain + " WHERE " + orChain("t.a", N);
        List<String> expectedPairs = List.of("1000|1000", "1|1", "2|2");

        for (int variant = 0; variant < 3; variant++) {
            Engine e = seeded();
            assertEquals("OK", e.execute("CREATE TABLE u (a INTEGER)").render());
            assertEquals("5 rows inserted", e.execute("INSERT INTO u VALUES (1),(2),(1000),(NULL),(7)").render());
            if (variant >= 1) {
                assertEquals("OK", e.execute("CREATE INDEX ta ON t (a) USING BTREE").render());
            }
            if (variant == 2) {
                assertEquals("OK", e.execute("CREATE INDEX ua ON u (a) USING HASH").render());
            }
            smallStack(() -> {
                assertEquals(expectedPairs, pairsSorted(e.execute(joinSql)));
                assertEquals(List.of(1L, 2L, 1000L), firstColumnSorted(e.execute(joinSqlWhere)));
                assertTrue(e.explain(joinSql).contains("Join"));
            });
        }
    }

    // ------------------------------------------------------------- (3) greške

    @Test
    void errorsInLongChain() throws Throwable {
        String tail = orChain("a", N - 1) + " OR a = 'x'";
        String head = "nosuch = 1 OR " + orChain("a", N - 2).substring("a = 1 OR ".length()) + " OR a = 'x'";
        Engine e = seeded();
        List<String> before = snapshot(e);
        smallStack(() -> {
            SqlException ex1 = assertThrows(SqlException.class, () -> e.execute("SELECT a FROM t WHERE " + tail));
            assertEquals("type mismatch: cannot compare INTEGER with TEXT", ex1.getMessage());
            SqlException ex2 = assertThrows(SqlException.class, () -> e.execute("SELECT a FROM t WHERE " + head));
            assertEquals("no such column: nosuch", ex2.getMessage());

            SqlException ex3 = assertThrows(SqlException.class,
                    () -> e.execute("UPDATE t SET b = 'bad' WHERE " + tail));
            assertEquals("type mismatch: cannot compare INTEGER with TEXT", ex3.getMessage());
            SqlException ex4 = assertThrows(SqlException.class, () -> e.execute("DELETE FROM t WHERE " + head));
            assertEquals("no such column: nosuch", ex4.getMessage());
            SqlException ex5 = assertThrows(SqlException.class, () -> e.explain("SELECT a FROM t WHERE " + tail));
            assertEquals("type mismatch: cannot compare INTEGER with TEXT", ex5.getMessage());
        });
        assertEquals(before, snapshot(e));
    }

    // ------------------------------------------------------------- (4) script mode i REPL

    private static final String OR_RESULT = "a\n----\n1\n2\n3\n4\n5\n1000\n(6 rows)";
    private static final String ONE_RESULT = "a\n----\n1000\n(1 row)";

    @Test
    void scriptModeWithLongChain(@TempDir Path dir) throws Throwable {
        String script = CREATE_T + ";\n" + INSERT_T + ";\n"
                + "SELECT a FROM t WHERE " + orChain("a", N) + ";\n"
                + "SELECT a FROM t WHERE a = 1000;\n";
        Path f = dir.resolve("long.sql");
        Files.writeString(f, script, StandardCharsets.UTF_8);
        String expected = "OK\n7 rows inserted\n" + OR_RESULT + "\n" + ONE_RESULT + "\n";

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        int[] code = {-1};
        smallStack(() -> code[0] = Main.run(new String[] {f.toString()},
                new ByteArrayInputStream(new byte[0]), ps));
        ps.flush();
        assertEquals(0, code[0]);
        assertEquals(expected, bos.toString(StandardCharsets.UTF_8));
    }

    @Test
    void replWithLongChain() throws Throwable {
        String input = CREATE_T + ";\n" + INSERT_T + ";\n"
                + "SELECT a FROM t WHERE " + orChain("a", N) + ";\n"
                + "SELECT a FROM t WHERE a = 1000;\n";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        smallStack(() -> new Repl(new BufferedReader(new StringReader(input)), ps).run());
        ps.flush();
        String out = bos.toString(StandardCharsets.UTF_8);
        int i = out.indexOf(OR_RESULT + "\n");
        assertTrue(i >= 0, "nedostaje rezultat lanca");
        int j = out.indexOf(ONE_RESULT + "\n", i + OR_RESULT.length());
        assertTrue(j > i, "nedostaje rezultat naredbe nakon lanca");
        assertTrue(!out.contains("error:"), out.length() > 2000 ? out.substring(0, 2000) : out);
    }

    // ------------------------------------------------------------- (5) zaštitna mreža

    @Test
    void safetyNetOnTinyStack() throws Throwable {
        // 199 zagrada + vanjski izraz = 200 razina, najviše što parser dopušta
        String deep = "SELECT a FROM t WHERE " + "(".repeat(Parser.MAX_EXPRESSION_DEPTH - 1) + "a = 1"
                + ")".repeat(Parser.MAX_EXPRESSION_DEPTH - 1);
        Engine e = seeded();
        // zagrijavanje na normalnom stogu: sve klase su učitane i inicijalizirane prije male niti
        assertEquals(List.of(1L), firstColumnSorted(e.execute(deep)));
        assertEquals("a\n-\n1\n(1 row)\n", ScriptRunner.runScript(e, deep + ";"));

        List<String> outcomes = new ArrayList<>();
        onStack(TINY_STACK, () -> {
            try {
                assertEquals(List.of(1L), firstColumnSorted(e.execute(deep)));
                outcomes.add("ok");
            } catch (SqlException ex) {
                assertEquals("statement too complex", ex.getMessage());
                outcomes.add("too complex");
            }
            String out = ScriptRunner.runScript(e, deep + ";");
            assertTrue(out.equals("a\n-\n1\n(1 row)\n") || out.equals("error: statement too complex\n"), out);
            outcomes.add(out);
        });
        assertEquals(2, outcomes.size());
        // engine ostaje upotrebljiv
        assertEquals(List.of(1000L), firstColumnSorted(e.execute("SELECT a FROM t WHERE a = 1000")));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 1000L), firstColumnSorted(e.execute("SELECT a FROM t WHERE a > 0")));
    }
}
