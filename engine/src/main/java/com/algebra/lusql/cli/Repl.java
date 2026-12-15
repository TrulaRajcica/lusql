package com.algebra.lusql.cli;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.engine.StatementSplitter;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.util.List;

public final class Repl {
    public static final String BANNER = "lusql — type SQL, .help for commands, .exit to quit";
    public static final String PROMPT = "lusql> ";
    public static final String CONTINUATION_PROMPT = "   ...> ";

    private final BufferedReader in;
    private final PrintStream out;
    private final Engine engine;

    public Repl(BufferedReader in, PrintStream out) {
        this(in, out, new Engine());
    }

    public Repl(BufferedReader in, PrintStream out, Engine engine) {
        this.in = in;
        this.out = out;
        this.engine = engine;
    }

    public void run() throws IOException {
        out.println(BANNER);
        String buf = "";
        while (true) {
            out.print(buf.isEmpty() ? PROMPT : CONTINUATION_PROMPT);
            String line = in.readLine();
            if (line == null) {
                if (!buf.isEmpty()) {
                    execute(buf);
                }
                break;
            }
            if (buf.isEmpty()) {
                if (line.isBlank()) {
                    continue;
                }
                String stripped = line.strip();
                if (stripped.startsWith(".")) {
                    if (meta(stripped)) {
                        break;
                    }
                    continue;
                }
            }
            buf += line + "\n";
            if (StatementSplitter.isComplete(buf)) {
                execute(buf);
                buf = "";
            }
        }
        out.flush();
    }

    private void execute(String text) {
        for (String piece : StatementSplitter.split(text)) {
            out.println(ScriptRunner.executeOne(engine, piece));
        }
    }

    /** Vraća true ako treba izaći. */
    private boolean meta(String stripped) {
        String[] parts = stripped.split("\\s+");
        String cmd = parts[0];
        switch (cmd) {
            case ".exit" -> {
                return true;
            }
            case ".help" -> {
                out.println("SQL statements end with ';'");
                out.println(".tables          list tables");
                out.println(".schema <table>  show table definition");
                out.println(".plan <select>   show query plan");
                out.println(".stats           show buffer pool statistics");
                out.println(".help           show this help");
                out.println(".exit            quit");
            }
            case ".stats" -> out.println(engine.stats());
            case ".plan" -> out.println(ScriptRunner.plan(engine, stripped.substring(5)));
            case ".tables" -> {
                List<String> names = engine.tableNames();
                if (names.isEmpty()) {
                    out.println("(no tables)");
                } else {
                    for (String n : names) {
                        out.println(n);
                    }
                }
            }
            case ".schema" -> {
                if (parts.length < 2) {
                    out.println("error: usage: .schema <table>");
                } else {
                    try {
                        out.println(engine.schemaSql(parts[1]));
                    } catch (SqlException e) {
                        out.println("error: " + e.getMessage());
                    }
                }
            }
            default -> out.println("error: unknown command: " + cmd);
        }
        return false;
    }
}
