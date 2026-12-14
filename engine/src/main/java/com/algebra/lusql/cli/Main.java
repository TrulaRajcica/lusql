package com.algebra.lusql.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Main {
    private Main() {
    }

    public static int run(String[] args, InputStream in, PrintStream out) throws IOException {
        if (args.length == 0) {
            new Repl(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out).run();
            return 0;
        }
        if (args.length == 1) {
            String content;
            try {
                content = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                out.println("error: cannot read file: " + args[0]);
                return 1;
            }
            out.print(ScriptRunner.runScript(new com.algebra.lusql.engine.Engine(), content));
            return 0;
        }
        out.println("usage: lusql [script.sql]");
        return 2;
    }

    public static void main(String[] args) throws IOException {
        int code = run(args, System.in, System.out);
        if (code != 0) {
            System.exit(code);
        }
    }
}
