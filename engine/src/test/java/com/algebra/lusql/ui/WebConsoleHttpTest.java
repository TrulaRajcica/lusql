package com.algebra.lusql.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class WebConsoleHttpTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(TIMEOUT)
            .build();
    private final List<WebConsole> consoles = new ArrayList<>();

    @AfterEach
    void stopAll() {
        consoles.forEach(WebConsole::stop);
    }

    private WebConsole start() throws IOException {
        WebConsole c = WebConsole.start(new Engine(), 0);
        consoles.add(c);
        return c;
    }

    private WebConsole start(ConsoleBackend backend) throws IOException {
        WebConsole c = WebConsole.start(backend, 0);
        consoles.add(c);
        return c;
    }

    /** Lažni backend: samo runScript. */
    private interface Script {
        String run(String sql);
    }

    private static ConsoleBackend fake(Script script) {
        return new ConsoleBackend() {
            @Override
            public String runScript(String sql) {
                return script.run(sql);
            }

            @Override
            public List<ScriptRunner.Outcome> outcomes(String sql) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static HttpRequest.Builder request(WebConsole c, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + c.port() + path))
                .timeout(TIMEOUT);
    }

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpRequest.Builder scriptRequest(WebConsole c, byte[] body) {
        return request(c, "/api/script").POST(HttpRequest.BodyPublishers.ofByteArray(body));
    }

    private HttpResponse<String> post(WebConsole c, byte[] body) throws Exception {
        return send(scriptRequest(c, body));
    }

    private HttpResponse<String> post(WebConsole c, String sql) throws Exception {
        return post(c, sql.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertResponse(int status, String body, HttpResponse<String> r) {
        assertEquals(status, r.statusCode());
        assertEquals(body, r.body());
        assertEquals("text/plain; charset=utf-8", r.headers().firstValue("Content-Type").orElse(null));
        assertEquals("nosniff", r.headers().firstValue("X-Content-Type-Options").orElse(null));
        assertEquals("no-store", r.headers().firstValue("Cache-Control").orElse(null));
    }

    @Test
    void startBindsLoopbackAndRejectsBadPort() throws Exception {
        WebConsole c = start();
        assertTrue(c.port() > 0);
        assertEquals("127.0.0.1", c.address().getAddress().getHostAddress());
        assertEquals(URI.create("http://127.0.0.1:" + c.port() + "/"), c.uri());
        for (int port : new int[] {-1, 65536}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> WebConsole.start(new Engine(), port));
            assertEquals("port out of range: " + port, e.getMessage());
        }
        assertThrows(NullPointerException.class, () -> WebConsole.start((Engine) null, 0));
    }

    @Test
    void scriptResponseEqualsScriptMode() throws Exception {
        String script = """
                CREATE TABLE t (id INTEGER, name TEXT);
                INSERT INTO t VALUES (1, 'Čakovec ☃');
                INSERT INTO t VALUES (2, 'b');
                SELECT * FROM t;
                UPDATE t SET name = 'c' WHERE id = 2;
                DELETE FROM t WHERE id = 2;
                SELEKT nesto;
                .plan SELECT * FROM t WHERE id = 1
                SELECT name FROM t;
                """;
        String expected = ScriptRunner.runScript(new Engine(), script);
        assertTrue(expected.contains("Čakovec ☃"));
        assertTrue(expected.contains("error: "));
        assertResponse(200, expected, post(start(), script));
    }

    @Test
    void stateSurvivesBetweenRequestsAndSqlErrorIsNotHttpError() throws Exception {
        WebConsole c = start();
        Engine reference = new Engine();
        String first = "CREATE TABLE t (a INTEGER);";
        String second = "INSERT INTO t VALUES (7); SELECT * FROM t;";
        assertResponse(200, ScriptRunner.runScript(reference, first), post(c, first));
        assertResponse(200, ScriptRunner.runScript(reference, second), post(c, second));
        HttpResponse<String> error = post(c, "SELECT * FROM missing;");
        assertResponse(200, "error: no such table: missing\n", error);
        String third = "SELECT * FROM t;";
        assertResponse(200, ScriptRunner.runScript(reference, third), post(c, third));
        assertResponse(200, "", post(c, ""));
    }

    @Test
    void unknownPathsAndWrongMethods() throws Exception {
        WebConsole c = start();
        assertResponse(404, "error: not found\n", send(request(c, "/nope").GET()));
        for (String path : List.of("/api/nope", "/api/script/x")) {
            assertResponse(404, "error: not found\n",
                    send(request(c, path).POST(HttpRequest.BodyPublishers.ofString("x"))));
        }
        for (HttpRequest.Builder b : List.of(request(c, "/api/script").GET(),
                request(c, "/api/script").PUT(HttpRequest.BodyPublishers.ofString("x")))) {
            HttpResponse<String> r = send(b);
            assertResponse(405, "error: method not allowed\n", r);
            assertEquals("POST", r.headers().firstValue("Allow").orElse(null));
        }
        // query string se ignorira
        assertResponse(200, "",
                send(request(c, "/api/script?x=1").POST(HttpRequest.BodyPublishers.noBody())));
    }

    @Test
    void bodyLimit() throws Exception {
        WebConsole c = start();

        byte[] exact = new byte[WebConsole.MAX_BODY_BYTES];
        Arrays.fill(exact, (byte) 'x');
        exact[0] = '-';
        exact[1] = '-';
        assertResponse(200, "", post(c, exact));

        byte[] over = new byte[WebConsole.MAX_BODY_BYTES + 1];
        Arrays.fill(over, (byte) ' ');
        byte[] create = "CREATE TABLE big (a INTEGER);".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(create, 0, over, 0, create.length);
        assertResponse(413, "error: request body too large (max 1048576 bytes)\n", post(c, over));
        assertResponse(200, "error: no such table: big\n", post(c, "SELECT * FROM big;"));

        byte[] huge = new byte[3 * 1024 * 1024];
        Arrays.fill(huge, (byte) ' ');
        try {
            assertEquals(413, post(c, huge).statusCode());
        } catch (IOException expected) {
            // server smije zatvoriti vezu prije nego klijent pošalje cijelo tijelo
        }
        assertResponse(200, "error: no such table: big\n", post(c, "SELECT * FROM big;"));
    }

    @Test
    void invalidUtf8() throws Exception {
        assertResponse(400, "error: request body is not valid UTF-8\n",
                post(start(), new byte[] {(byte) 0xC3, (byte) 0x28}));
    }

    @Test
    void originCheck() throws Exception {
        WebConsole c = start();
        byte[] create = "CREATE TABLE o (a INTEGER);".getBytes(StandardCharsets.UTF_8);
        for (String origin : List.of("http://evil.example", "null")) {
            assertResponse(403, "error: forbidden origin\n",
                    send(scriptRequest(c, create).header("Origin", origin)));
        }
        assertResponse(200, "error: no such table: o\n", post(c, "SELECT * FROM o;"));
        for (String host : List.of("127.0.0.1", "localhost")) {
            HttpResponse<String> r = send(scriptRequest(c, new byte[0])
                    .header("Origin", "http://" + host + ":" + c.port()));
            assertResponse(200, "", r);
        }
    }

    @Test
    void backendFailureAffectsOnlyThatRequest() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        WebConsole c = start(fake(sql -> {
            int n = calls.incrementAndGet();
            if (n == 1) {
                throw new RuntimeException("boom secret");
            }
            if (n == 2) {
                throw new AssertionError("boom secret");
            }
            return "ok\n";
        }));
        assertResponse(500, "error: internal error\n", post(c, "a"));
        HttpResponse<String> second = post(c, "b");
        assertResponse(500, "error: internal error\n", second);
        assertFalse(second.body().contains("boom"));
        assertFalse(second.body().contains("java."));
        assertResponse(200, "ok\n", post(c, "c"));
    }

    @Test
    void backendIsNeverEnteredConcurrently() throws Exception {
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger max = new AtomicInteger();
        Set<String> threads = ConcurrentHashMap.newKeySet();
        WebConsole c = start(fake(sql -> {
            max.accumulateAndGet(inside.incrementAndGet(), Math::max);
            threads.add(Thread.currentThread().getName());
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            } finally {
                inside.decrementAndGet();
            }
            return "ok\n";
        }));
        List<CompletableFuture<HttpResponse<String>>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            futures.add(client.sendAsync(scriptRequest(c, new byte[] {'x'}).build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        for (CompletableFuture<HttpResponse<String>> f : futures) {
            assertResponse(200, "ok\n", f.get(30, TimeUnit.SECONDS));
        }
        assertEquals(1, max.get());
        assertFalse(threads.isEmpty());
        assertTrue(threads.stream().allMatch(n -> n.startsWith("lusql-web-")), threads.toString());
    }

    @Test
    void concurrentInsertsOnRealEngine() throws Exception {
        WebConsole c = start();
        assertEquals(200, post(c, "CREATE TABLE t (a INTEGER);").statusCode());
        List<CompletableFuture<Void>> workers = new ArrayList<>();
        for (int w = 0; w < 8; w++) {
            int base = w * 25;
            CompletableFuture<Void> done = new CompletableFuture<>();
            workers.add(done);
            new Thread(() -> {
                try {
                    for (int k = base; k < base + 25; k++) {
                        assertResponse(200, "1 row inserted\n",
                                post(c, "INSERT INTO t VALUES (" + k + ");"));
                    }
                    done.complete(null);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            }).start();
        }
        for (CompletableFuture<Void> f : workers) {
            f.get(30, TimeUnit.SECONDS);
        }
        String all = post(c, "SELECT * FROM t;").body();
        assertTrue(all.endsWith("(200 rows)\n"), all);
        assertFalse(all.contains("internal error"));
    }

    @Test
    void stopIsIdempotentAndReleasesPort() throws Exception {
        WebConsole c = start();
        int port = c.port();
        CompletableFuture<Void> waiter = CompletableFuture.runAsync(() -> {
            try {
                c.awaitStop();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        c.stop();
        c.stop();
        c.close();
        assertThrows(IOException.class, () -> new Socket("127.0.0.1", port).close());
        waiter.get(5, TimeUnit.SECONDS);
        c.awaitStop();
    }
}
