package com.algebra.lusql.cli;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.engine.StatementSplitter;

public final class ScriptRunner {
    private ScriptRunner() {
    }

    /** Izvrši jednu naredbu; vraća renderirani rezultat ili poruku greške (bez završnog newlinea). */
    static String executeOne(Engine engine, String statement) {
        try {
            return engine.execute(statement).render();
        } catch (SqlException e) {
            return "error: " + e.getMessage();
        } catch (RuntimeException e) {
            return "error: internal error: " + e;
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
