package com.algebra.lusql.cli;

import com.algebra.lusql.ui.WebConsole;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

public final class Main {
    private Main() {
    }

    public static final int DEFAULT_WEB_PORT = 8080;

    static final String WEB_USAGE = "usage: lusql [--data <dir>] --web [port]";

    public static int run(String[] args, InputStream in, PrintStream out) throws IOException {
        if (isWebMode(args)) {
            return runWeb(args, out, console -> {
                Thread main = Thread.currentThread();
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    console.stop();
                    try {
                        main.join(5000);
                    } catch (InterruptedException ignored) {
                        // JVM se ionako gasi
                    }
                }, "lusql-web-shutdown"));
            });
        }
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
        com.algebra.lusql.engine.Engine opened = openDatabase(args[1], out);
        if (opened == null) {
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

    /** Otvara perzistentnu bazu; kod greške ispisuje poruku i vraća null. */
    private static com.algebra.lusql.engine.Engine openDatabase(String dirArg, PrintStream out) {
        try {
            Path dir = Path.of(dirArg);
            if (Files.exists(dir) && !Files.isDirectory(dir)) {
                out.println("error: cannot open database: not a directory: " + dirArg);
                return null;
            }
            return com.algebra.lusql.engine.Engine.open(dir,
                    com.algebra.lusql.engine.Engine.DEFAULT_POOL_PAGES);
        } catch (java.io.UncheckedIOException e) {
            // bez poruke iznimke: ona nosi ime Java klase
            out.println("error: cannot open database: i/o error: " + dirArg);
            return null;
        } catch (IllegalStateException | IllegalArgumentException e) {
            out.println("error: cannot open database: " + e.getMessage());
            return null;
        }
    }

    private static boolean isWebMode(String[] args) {
        return (args.length >= 1 && args[0].equals("--web"))
                || (args.length >= 3 && args[0].equals("--data") && args[2].equals("--web"));
    }

    /** Pokreće web konzolu i blokira dok se ona ne zaustavi. */
    static int runWeb(String[] args, PrintStream out,
            Consumer<WebConsole> onStarted) throws IOException {
        if (!isWebMode(args)) {
            out.println(WEB_USAGE);
            return 2;
        }
        boolean persistent = args[0].equals("--data");
        int portIndex = persistent ? 3 : 1;
        if (args.length > portIndex + 1) {
            out.println(WEB_USAGE);
            return 2;
        }
        int port = DEFAULT_WEB_PORT;
        if (args.length == portIndex + 1) {
            String value = args[portIndex];
            if (!value.matches("[0-9]{1,5}") || Integer.parseInt(value) > 65535) {
                out.println("error: invalid port: " + value);
                return 2;
            }
            port = Integer.parseInt(value);
        }
        com.algebra.lusql.engine.Engine opened = persistent
                ? openDatabase(args[1], out)
                : new com.algebra.lusql.engine.Engine();
        if (opened == null) {
            return 1;
        }
        boolean interrupted = false;
        try (com.algebra.lusql.engine.Engine engine = opened) {
            WebConsole console;
            try {
                console = WebConsole.start(engine, port);
            } catch (IOException e) {
                out.println("error: cannot start web console: "
                        + (e.getMessage() != null ? e.getMessage() : "i/o error"));
                return 1;
            }
            try {
                out.println("lusql web console: " + console.uri());
                out.flush();
                onStarted.accept(console);
                console.awaitStop();
            } catch (InterruptedException e) {
                interrupted = true;
            } finally {
                console.stop();
                // status se vraća tek nakon close(): prekinuta dretva ne može pisati u datoteke
                interrupted |= Thread.interrupted();
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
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
