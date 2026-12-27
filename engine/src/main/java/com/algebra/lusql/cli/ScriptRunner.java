package com.algebra.lusql.cli;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.engine.StatementSplitter;
import com.algebra.lusql.executor.Result;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class ScriptRunner {
    private ScriptRunner() {
    }

    /**
     * Ishod jedne naredbe: točno jedno od result, plan i error nije null.
     * Polje error ne sadrži prefiks "error: ".
     */
    public record Outcome(String statement, Result result, String plan, String error) {
        public Outcome {
            Objects.requireNonNull(statement, "statement");
            int set = (result != null ? 1 : 0) + (plan != null ? 1 : 0) + (error != null ? 1 : 0);
            if (set != 1) {
                throw new IllegalArgumentException("exactly one of result, plan, error must be set");
            }
        }

        /** Tekstualni prikaz ishoda (bez završnog newlinea). */
        public String render() {
            if (result != null) {
                return result.render();
            }
            return plan != null ? plan : "error: " + error;
        }
    }

    /** Izvrši jednu naredbu i vrati strukturirani ishod. */
    public static Outcome outcome(Engine engine, String statement) {
        String text = statement;
        while (true) {
            int nl = text.indexOf('\n');
            String first = nl < 0 ? text : text.substring(0, nl);
            String s = first.strip();
            if (nl >= 0 && (s.isEmpty() || s.startsWith("--"))) {
                text = text.substring(nl + 1);
            } else {
                break;
            }
        }
        String t = text.strip();
        if (t.startsWith(".plan") && (t.length() == 5 || Character.isWhitespace(t.charAt(5)))) {
            return planOutcome(engine, statement, t.substring(5));
        }
        try {
            return new Outcome(statement, engine.execute(statement), null, null);
        } catch (SqlException e) {
            return failure(statement, String.valueOf(e.getMessage()));
        } catch (RuntimeException e) {
            return failure(statement, "internal error: " + e);
        } catch (StackOverflowError e) {
            return failure(statement, "statement too complex");
        }
    }

    /** Ishodi svih naredbi skripte, redom. */
    public static List<Outcome> outcomes(Engine engine, String script) {
        List<Outcome> out = new ArrayList<>();
        for (String piece : StatementSplitter.split(script)) {
            out.add(outcome(engine, piece));
        }
        return List.copyOf(out);
    }

    /** Izvrši jednu naredbu; vraća renderirani rezultat ili poruku greške (bez završnog newlinea). */
    static String executeOne(Engine engine, String statement) {
        return outcome(engine, statement).render();
    }

    /** Tekst plana ili poruka greške za .plan; sql je ostatak retka iza ".plan". */
    static String plan(Engine engine, String sql) {
        return planOutcome(engine, sql, sql).render();
    }

    private static Outcome planOutcome(Engine engine, String statement, String sql) {
        String q = sql.strip();
        if (q.isEmpty()) {
            return failure(statement, "usage: .plan <select>");
        }
        try {
            return new Outcome(statement, null, engine.explain(q), null);
        } catch (SqlException e) {
            return failure(statement, String.valueOf(e.getMessage()));
        } catch (RuntimeException e) {
            return failure(statement, "internal error: " + e);
        } catch (StackOverflowError e) {
            return failure(statement, "statement too complex");
        }
    }

    private static Outcome failure(String statement, String error) {
        return new Outcome(statement, null, null, error);
    }

    public static String runScript(Engine engine, String script) {
        StringBuilder sb = new StringBuilder();
        for (String piece : StatementSplitter.split(script)) {
            sb.append(executeOne(engine, piece)).append("\n");
        }
        return sb.toString();
    }
}
