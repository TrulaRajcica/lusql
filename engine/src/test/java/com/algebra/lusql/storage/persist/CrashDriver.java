package com.algebra.lusql.storage.persist;

import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.Parser;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dijete-proces za {@link KillAndReloadTest}: gradi isti stog kao {@code Engine.open} i u točno
 * određenoj točki scenarija umire s {@code Runtime.getRuntime().halt(77)} - bez close-a, bez
 * shutdown hookova i bez flush-a pohrane, što je s gledišta JVM-a isto kao kill -9.
 *
 * <p>Argumenti: {@code args[0]} = direktorij baze, {@code args[1]} = ime scenarija. Nakon svake
 * izvršene naredbe ispisuje {@code "ok <redni broj>"} (1-based) i flusha stdout. Točka halta je
 * redni broj poziva CatalogSinka unutar scenarija (prije ili nakon delegiranja na pravi sink), ili
 * kraj scenarija.
 */
final class CrashDriver {

    /** Izlazni kod koji dokazuje da se halt dogodio upravo u točki scenarija. */
    static final int HALT_CODE = 77;

    private CrashDriver() {
    }

    /** Opis scenarija: naredbe i točka halta. haltCall 0 = nikad kroz sink. */
    record Scenario(List<String> statements, int haltCall, boolean haltBeforeSave, boolean haltAtEnd) {
    }

    private static final String USERS_CREATE = "CREATE TABLE users (id INTEGER, name TEXT, age INTEGER)";
    private static final String USERS_INSERT =
            "INSERT INTO users VALUES (1,'Ada',30),(2,'Ben',NULL),(3,'Cy',40)";
    private static final String USERS_ALTER = "ALTER TABLE users ADD COLUMN city TEXT";

    static String hundredRowsInsert() {
        StringBuilder sb = new StringBuilder("INSERT INTO t VALUES ");
        for (int i = 0; i < 100; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('(').append(i % 10).append(", 'r").append(i).append("')");
        }
        return sb.toString();
    }

    /** Scenarij po imenu; testni oracle koristi iste naredbe. */
    static Scenario scenario(String name) {
        return switch (name) {
            case "alter-before-save" -> new Scenario(
                    List.of(USERS_CREATE, USERS_INSERT, USERS_ALTER), 2, true, false);
            case "alter-after-save" -> new Scenario(
                    List.of(USERS_CREATE, USERS_INSERT, USERS_ALTER), 2, false, false);
            case "rows-after-alter" -> new Scenario(
                    List.of(USERS_CREATE, USERS_INSERT, USERS_ALTER,
                            "INSERT INTO users VALUES (4,'Dee',22,'Split')",
                            "UPDATE users SET city = 'Zagreb' WHERE id = 1"),
                    0, false, true);
            case "drop-after-save" -> new Scenario(
                    List.of("CREATE TABLE t (a INTEGER, b TEXT)",
                            "INSERT INTO t VALUES (1,'old1'),(2,'old2')",
                            "CREATE INDEX idx_t ON t(a) USING HASH",
                            "DROP TABLE t"),
                    3, false, false);
            case "create-after-save" -> new Scenario(
                    List.of("CREATE TABLE t (a INTEGER)"), 1, false, false);
            case "index-after-save" -> new Scenario(
                    List.of("CREATE TABLE t (a INTEGER, b TEXT)",
                            hundredRowsInsert(),
                            "CREATE INDEX idx_t_a ON t(a) USING BTREE"),
                    2, false, false);
            default -> throw new IllegalArgumentException("unknown scenario: " + name);
        };
    }

    private static void halt() {
        Runtime.getRuntime().halt(HALT_CODE);
    }

    public static void main(String[] args) {
        if (args.length != 2) {
            System.out.println("usage: CrashDriver <dir> <scenario>");
            System.out.flush();
            System.exit(2);
        }
        Path dir = Path.of(args[0]);
        Scenario sc = scenario(args[1]);

        // isti redoslijed kao Engine.open
        Catalog catalog = CatalogFile.load(dir);
        BufferPool pool = new BufferPool(8);
        PersistentStorage persistent = new PersistentStorage(dir, catalog, pool);
        IndexedStorage storage = new IndexedStorage(catalog, persistent);
        for (String t : catalog.tableNames()) {
            for (IndexDef def : catalog.indexes(t)) {
                storage.createIndex(def);
            }
        }

        CatalogSink real = CatalogFile.sink(dir);
        int[] calls = {0};
        CatalogSink halting = c -> {
            calls[0]++;
            boolean point = calls[0] == sc.haltCall();
            if (point && sc.haltBeforeSave()) {
                halt();
            }
            real.save(c);
            if (point && !sc.haltBeforeSave()) {
                halt();
            }
        };
        Executor executor = new Executor(catalog, storage, halting);
        Analyzer analyzer = new Analyzer(catalog);

        List<String> done = new ArrayList<>();
        int n = 0;
        for (String sql : sc.statements()) {
            executor.execute(analyzer.analyze(Parser.parse(sql)));
            n++;
            done.add(sql);
            System.out.println("ok " + n);
            System.out.flush();
        }
        if (sc.haltAtEnd()) {
            halt();
        }
        // halt se nije dogodio: test to vidi po izlaznom kodu različitom od 77
        System.out.println("finished without halt after " + done.size() + " statements");
        System.out.flush();
        System.exit(3);
    }
}
