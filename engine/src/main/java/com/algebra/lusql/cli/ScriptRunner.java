package com.algebra.lusql.cli;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.engine.StatementSplitter;

public final class ScriptRunner {
    private ScriptRunner() {
    }

    /** Izvrši jednu naredbu; vraća renderirani rezultat ili poruku greške (bez završnog newlinea). */
    static String executeOne(Engine engine, String statement) {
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
            return plan(engine, t.substring(5));
        }
        try {
            return engine.execute(statement).render();
        } catch (SqlException e) {
            return "error: " + e.getMessage();
        } catch (RuntimeException e) {
            return "error: internal error: " + e;
        } catch (StackOverflowError e) {
            return "error: statement too complex";
        }
    }

    /** Tekst plana ili poruka greške za .plan; sql je ostatak retka iza ".plan". */
    static String plan(Engine engine, String sql) {
        String q = sql.strip();
        if (q.isEmpty()) {
            return "error: usage: .plan <select>";
        }
        try {
            return engine.explain(q);
        } catch (SqlException e) {
            return "error: " + e.getMessage();
        } catch (RuntimeException e) {
            return "error: internal error: " + e;
        } catch (StackOverflowError e) {
            return "error: statement too complex";
        }
    }

    public static String runScript(Engine engine, String script) {
        StringBuilder sb = new StringBuilder();
        for (String piece : StatementSplitter.split(script)) {
            sb.append(executeOne(engine, piece)).append("\n");
        }
        return sb.toString();
    }
}
