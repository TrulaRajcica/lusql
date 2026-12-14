package com.algebra.lusql.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;

public final class Repl {
    public static final String BANNER = "lusql — type SQL, .help for commands, .exit to quit";
    public static final String PROMPT = "lusql> ";

    private final BufferedReader in;
    private final PrintStream out;

    public Repl(BufferedReader in, PrintStream out) {
        this.in = in;
        this.out = out;
    }

    public void run() throws IOException {
        out.println(BANNER);
        while (true) {
            out.print(PROMPT);
            String line = in.readLine();
            if (line == null || line.strip().equals(".exit")) {
                break;
            }
            if (line.isBlank()) {
                continue;
            }
            out.println(line.strip());
        }
        out.flush();
    }
}
