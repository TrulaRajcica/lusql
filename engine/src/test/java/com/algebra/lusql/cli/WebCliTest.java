package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.ui.WebConsole;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Uspješni put ide samo kroz runWeb s portom 0; run() bi blokirao, a 8080 se nikad ne veže. */
@Timeout(60)
class WebCliTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String NL = System.lineSeparator();

    @TempDir
    Path tmp;

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .build();

    private String output() {
        out.flush();
        return bytes.toString(StandardCharsets.UTF_8);
    }

    private static final Consumer<WebConsole> NEVER = console -> {
        console.stop();
        throw new AssertionError("callback se ne smije pozvati");
    };

    private HttpResponse<String> send(HttpRequest.Builder builder) {
        try {
            return client.send(builder.timeout(TIMEOUT).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private String script(WebConsole console, String sql) {
        HttpResponse<String> response = send(HttpRequest.newBuilder(console.uri().resolve("api/script"))
                .POST(HttpRequest.BodyPublishers.ofString(sql, StandardCharsets.UTF_8)));
        assertEquals(200, response.statusCode());
        return response.body();
    }

    private static void assertRefused(int port) {
        assertThrows(IOException.class, () -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            }
        });
    }

    @Test
    void inMemoryConsoleServesPageAndScript() throws Exception {
        String sql = "CREATE TABLE t (id INTEGER, v TEXT);\n"
                + "INSERT INTO t VALUES (1,'a'),(2,'b');\nSELECT * FROM t;\n";
        AtomicInteger port = new AtomicInteger();

        int code = Main.runWeb(new String[] {"--web", "0"}, out, console -> {
            port.set(console.port());
            assertTrue(console.port() > 0);
            assertEquals("lusql web console: http://127.0.0.1:" + console.port() + "/" + NL, output());
            HttpResponse<String> page = send(HttpRequest.newBuilder(console.uri()).GET());
            assertEquals(200, page.statusCode());
            assertEquals("text/html; charset=utf-8",
                    page.headers().firstValue("Content-Type").orElse(null));
            assertEquals(ScriptRunner.runScript(new Engine(), sql), script(console, sql));
            console.stop();
        });

        assertEquals(0, code);
        assertRefused(port.get());
    }

    @Test
    void persistentConsoleKeepsData() throws Exception {
        Path dir = tmp.resolve("db");
        String[] args = {"--data", dir.toString(), "--web", "0"};

        assertEquals(0, Main.runWeb(args, out, console -> {
            script(console, "CREATE TABLE t (id INTEGER, v TEXT);\nINSERT INTO t VALUES (1,'a');\n");
            console.stop();
        }));
        assertEquals(0, Main.runWeb(args, out, console -> {
            String result = script(console, "SELECT * FROM t;\n");
            assertTrue(result.contains("(1 row)"), result);
            console.stop();
        }));

        try (Engine engine = Engine.open(dir, 4)) {
            String result = ScriptRunner.executeOne(engine, "SELECT * FROM t;");
            assertTrue(result.contains("(1 row)"), result);
        }
    }

    @Test
    void failingCallbackStopsServerAndPropagates() {
        AtomicInteger port = new AtomicInteger();
        IllegalStateException failure = new IllegalStateException("boom");

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> Main.runWeb(new String[] {"--web", "0"}, out, console -> {
                    port.set(console.port());
                    throw failure;
                }));

        assertTrue(thrown.equals(failure));
        assertRefused(port.get());
    }

    @Test
    void invalidPort() throws Exception {
        Path dir = tmp.resolve("missing");
        for (String port : new String[] {"abc", "65536", "-1", ""}) {
            bytes.reset();
            assertEquals(2, Main.runWeb(new String[] {"--web", port}, out, NEVER));
            assertEquals("error: invalid port: " + port + NL, output());

            bytes.reset();
            assertEquals(2, Main.runWeb(
                    new String[] {"--data", dir.toString(), "--web", port}, out, NEVER));
            assertEquals("error: invalid port: " + port + NL, output());
            assertFalse(Files.exists(dir));
        }
    }

    @Test
    void extraArguments() throws Exception {
        String dir = tmp.resolve("db").toString();
        String[][] cases = {{"--web", "0", "x"}, {"--data", dir, "--web", "0", "x"}};
        for (String[] args : cases) {
            bytes.reset();
            assertEquals(2, Main.runWeb(args, out, NEVER));
            assertEquals(Main.WEB_USAGE + NL, output());
        }
    }

    @Test
    void busyPort() throws Exception {
        try (ServerSocket busy = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            String port = Integer.toString(busy.getLocalPort());

            assertEquals(1, Main.runWeb(new String[] {"--web", port}, out, NEVER));

            assertTrue(output().startsWith("error: cannot start web console: "), output());
        }
    }

    @Test
    void dataPathIsRegularFile() throws Exception {
        Path file = tmp.resolve("plain");
        Files.writeString(file, "x");

        assertEquals(1, Main.runWeb(
                new String[] {"--data", file.toString(), "--web", "0"}, out, NEVER));

        assertEquals("error: cannot open database: not a directory: " + file + NL, output());
    }

    @Test
    void defaultPort() {
        assertEquals(8080, Main.DEFAULT_WEB_PORT);
    }

    @Test
    void oldUsageUnchanged() throws Exception {
        String[][] cases = {{"a", "b"}, {"--data"}};
        for (String[] args : cases) {
            bytes.reset();
            assertEquals(2, Main.run(args, new ByteArrayInputStream(new byte[0]), out));
            assertEquals("usage: lusql [--data <dir>] [script.sql]" + NL, output());
        }
    }
}
