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
        if (args.length >= 1 && args[0].equals("--data")) {
            return runPersistent(args, in, out);
        }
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
        out.println(USAGE);
        return 2;
    }

    private static final String USAGE = "usage: lusql [--data <dir>] [script.sql]";

    private static int runPersistent(String[] args, InputStream in, PrintStream out) throws IOException {
        if (args.length < 2 || args.length > 3) {
            out.println(USAGE);
            return 2;
        }
        String content = null;
        if (args.length == 3) {
            try {
                content = Files.readString(Path.of(args[2]), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException e) {
                out.println("error: cannot read file: " + args[2]);
                return 1;
            }
        }
        com.algebra.lusql.engine.Engine opened;
        try {
            Path dir = Path.of(args[1]);
            if (Files.exists(dir) && !Files.isDirectory(dir)) {
                out.println("error: cannot open database: not a directory: " + args[1]);
                return 1;
            }
            opened = com.algebra.lusql.engine.Engine.open(dir,
                    com.algebra.lusql.engine.Engine.DEFAULT_POOL_PAGES);
        } catch (java.io.UncheckedIOException e) {
            // bez poruke iznimke: ona nosi ime Java klase
            out.println("error: cannot open database: i/o error: " + args[1]);
            return 1;
        } catch (IllegalStateException | IllegalArgumentException e) {
            out.println("error: cannot open database: " + e.getMessage());
            return 1;
        }
        try (com.algebra.lusql.engine.Engine engine = opened) {
            if (content == null) {
                new Repl(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out, engine).run();
            } else {
                out.print(ScriptRunner.runScript(engine, content));
            }
        }
        return 0;
    }

    public static void main(String[] args) throws IOException {
        int code = run(args, System.in, System.out);
        if (code != 0) {
            System.exit(code);
        }
    }
}
