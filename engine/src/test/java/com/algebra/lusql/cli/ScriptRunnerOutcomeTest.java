package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.StatementSplitter;
import com.algebra.lusql.executor.Result;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScriptRunnerOutcomeTest {

    @Test
    void renderedOutcomesEqualRunScript() throws IOException {
        String[] scripts = {
            "src/test/sql/pass_tier.sql", "src/test/sql/join_tier.sql", "src/test/sql/index_tier.sql",
            "demo/1_pass.sql", "demo/2_join.sql", "demo/3_index.sql"
        };
        for (String path : scripts) {
            String script = Files.readString(Path.of(path), StandardCharsets.UTF_8);
            StringBuilder sb = new StringBuilder();
            for (ScriptRunner.Outcome o : ScriptRunner.outcomes(new Engine(), script)) {
                sb.append(o.render()).append('\n');
            }
            assertFalse(sb.isEmpty(), path);
            assertEquals(ScriptRunner.runScript(new Engine(), script), sb.toString(), path);
        }
    }

    @Test
    void outcomesAreStructured() {
        String script = "CREATE TABLE t (a INTEGER, b TEXT, f BOOLEAN); "
                + "INSERT INTO t VALUES (1,'x',TRUE),(2,NULL,FALSE); "
                + "SELECT * FROM t WHERE a = 1; "
                + "UPDATE t SET b = 'y' WHERE a = 2; "
                + "DELETE FROM t WHERE a = 1; "
                + ".plan SELECT * FROM t; "
                + "-- komentar\n.plan SELECT * FROM t; "
                + "SELECT nope FROM t; "
                + ".plan DELETE FROM t; "
                + ".plan";
        List<ScriptRunner.Outcome> out = ScriptRunner.outcomes(new Engine(), script);
        List<String> pieces = StatementSplitter.split(script);
        assertEquals(10, out.size());
        assertEquals(pieces.size(), out.size());
        for (int i = 0; i < out.size(); i++) {
            ScriptRunner.Outcome o = out.get(i);
            assertEquals(pieces.get(i), o.statement());
            int set = (o.result() != null ? 1 : 0) + (o.plan() != null ? 1 : 0)
                    + (o.error() != null ? 1 : 0);
            assertEquals(1, set, o.statement());
        }

        assertEquals(Result.Kind.OK, out.get(0).result().kind());
        assertEquals(Result.Kind.INSERTED, out.get(1).result().kind());
        assertEquals(2, out.get(1).result().count());

        Result rows = out.get(2).result();
        assertEquals(Result.Kind.ROWS, rows.kind());
        assertEquals(List.of("a", "b", "f"), rows.columns());
        assertEquals(1, rows.rows().size());
        assertArrayEquals(new Object[] {1L, "x", true}, rows.rows().get(0));

        assertEquals(Result.Kind.UPDATED, out.get(3).result().kind());
        assertEquals(1, out.get(3).result().count());
        assertEquals(Result.Kind.DELETED, out.get(4).result().kind());
        assertEquals(1, out.get(4).result().count());

        assertTrue(out.get(5).plan() != null && !out.get(5).plan().isEmpty());
        assertEquals(out.get(5).plan(), out.get(6).plan());

        assertEquals("no such column: nope", out.get(7).error());
        assertEquals("plan is only available for SELECT", out.get(8).error());
        assertEquals("usage: .plan <select>", out.get(9).error());
        assertEquals("error: usage: .plan <select>", out.get(9).render());
    }

    @Test
    void closedPersistentEngineGivesInternalError(@TempDir Path dir) {
        Engine engine = Engine.open(dir, 4);
        engine.close();
        for (String statement : new String[] {"SELECT * FROM t", ".plan SELECT * FROM t"}) {
            ScriptRunner.Outcome o = ScriptRunner.outcome(engine, statement);
            assertNull(o.result());
            assertNull(o.plan());
            assertTrue(o.error().startsWith("internal error: "), o.error());
            assertTrue(o.render().startsWith("error: internal error: "), o.render());
        }
    }

    @Test
    void outcomeRequiresExactlyOneValue() {
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptRunner.Outcome("x", null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptRunner.Outcome("x", Result.ok(), "plan", null));
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptRunner.Outcome("x", Result.ok(), null, "e"));
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptRunner.Outcome("x", null, "plan", "e"));
        assertThrows(NullPointerException.class,
                () -> new ScriptRunner.Outcome(null, Result.ok(), null, null));
    }

    @Test
    void cellTextAndTableRendering() {
        assertEquals("NULL", Result.cellText(null));
        assertEquals("TRUE", Result.cellText(true));
        assertEquals("FALSE", Result.cellText(false));
        assertEquals("42", Result.cellText(42L));
        assertEquals("a b", Result.cellText("a b"));
        Result r = Result.rows(List.of("a", "b", "f"),
                List.of(new Object[] {1L, null, true}, new Object[] {22L, "x", false}));
        assertEquals("a  | b    | f\n"
                + "---+------+------\n"
                + "1  | NULL | TRUE\n"
                + "22 | x    | FALSE\n"
                + "(2 rows)", r.render());
    }

    @Test
    void emptyScriptsGiveImmutableEmptyList() {
        assertTrue(ScriptRunner.outcomes(new Engine(), "").isEmpty());
        assertTrue(ScriptRunner.outcomes(new Engine(), "-- samo komentar\n").isEmpty());
        List<ScriptRunner.Outcome> empty = ScriptRunner.outcomes(new Engine(), "");
        List<ScriptRunner.Outcome> one =
                ScriptRunner.outcomes(new Engine(), "CREATE TABLE t (a INTEGER);");
        ScriptRunner.Outcome extra = new ScriptRunner.Outcome("x", Result.ok(), null, null);
        assertThrows(UnsupportedOperationException.class, () -> empty.add(extra));
        assertThrows(UnsupportedOperationException.class, () -> one.add(extra));
        assertThrows(UnsupportedOperationException.class, () -> one.remove(0));
    }
}
