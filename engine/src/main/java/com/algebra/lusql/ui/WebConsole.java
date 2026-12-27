package com.algebra.lusql.ui;

import com.algebra.lusql.engine.Engine;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lokalna web konzola: HTTP server koji sluša samo na 127.0.0.1. Engine nije thread-safe pa se
 * backend poziva isključivo pod jednim lockom. Engine se ne zatvara; njime upravlja pozivatelj.
 */
public final class WebConsole implements AutoCloseable {

    public static final int MAX_BODY_BYTES = 1_048_576;
    public static final int THREADS = 4;

    public static final String PAGE_CSP = "default-src 'none'; script-src 'unsafe-inline'; "
            + "style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'";

    private static final String HOST = "127.0.0.1";
    private static final String TEXT = "text/plain; charset=utf-8";
    private static final String HTML = "text/html; charset=utf-8";

    private final ConsoleBackend backend;
    private final HttpServer server;
    private final ExecutorService executor;
    private final Object backendLock = new Object();
    private final CountDownLatch stopped = new CountDownLatch(1);
    private boolean stopRequested; // čuva ga monitor od this

    private record Response(int status, String body, String allow, String contentType, String csp) {
        static Response ok(String body) {
            return new Response(200, body, null, TEXT, null);
        }

        static Response html(String body) {
            return new Response(200, body, null, HTML, null);
        }

        static Response page() {
            return new Response(200, ConsolePage.HTML, null, HTML, PAGE_CSP);
        }

        static Response error(int status, String message) {
            return new Response(status, message + "\n", null, TEXT, null);
        }

        static Response methodNotAllowed(String allow) {
            return new Response(405, "error: method not allowed\n", allow, TEXT, null);
        }
    }

    private WebConsole(ConsoleBackend backend, HttpServer server, ExecutorService executor) {
        this.backend = backend;
        this.server = server;
        this.executor = executor;
    }

    public static WebConsole start(Engine engine, int port) throws IOException {
        Objects.requireNonNull(engine, "engine");
        checkPort(port);
        return start(new EngineBackend(engine), port);
    }

    static WebConsole start(ConsoleBackend backend, int port) throws IOException {
        Objects.requireNonNull(backend, "backend");
        checkPort(port);
        HttpServer server =
                HttpServer.create(new InetSocketAddress(InetAddress.getByName(HOST), port), 0);
        AtomicInteger threadNumber = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(THREADS, task -> {
            Thread thread = new Thread(task, "lusql-web-" + threadNumber.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        WebConsole console = new WebConsole(backend, server, executor);
        server.createContext("/", console::handle);
        server.setExecutor(executor);
        server.start();
        return console;
    }

    private static void checkPort(int port) {
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("port out of range: " + port);
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public InetSocketAddress address() {
        return server.getAddress();
    }

    public URI uri() {
        return URI.create("http://" + HOST + ":" + port() + "/");
    }

    public synchronized void stop() {
        if (stopRequested) {
            return;
        }
        stopRequested = true;
        try {
            server.stop(0);
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        } finally {
            stopped.countDown();
        }
    }

    public void awaitStop() throws InterruptedException {
        stopped.await();
    }

    @Override
    public void close() {
        stop();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            Response response;
            try {
                response = route(exchange);
            } catch (RuntimeException | Error e) {
                System.err.println("lusql web: request failed: " + e.getClass().getName());
                response = Response.error(500, "error: internal error");
            }
            send(exchange, response);
        } finally {
            exchange.close();
        }
    }

    private Response route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        if ("/".equals(path)) {
            return "GET".equals(method) ? Response.page() : Response.methodNotAllowed("GET");
        }
        boolean query = "/api/query".equals(path);
        if (!query && !"/api/script".equals(path)) {
            return Response.error(404, "error: not found");
        }
        if (!"POST".equals(method)) {
            return Response.methodNotAllowed("POST");
        }
        return execute(exchange, query);
    }

    /** Zajednička pravila za oba API puta; query bira HTML fragment umjesto teksta. */
    private Response execute(HttpExchange exchange, boolean query) throws IOException {
        if (!originAllowed(exchange)) {
            return Response.error(403, "error: forbidden origin");
        }
        byte[] body = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            return Response.error(413,
                    "error: request body too large (max " + MAX_BODY_BYTES + " bytes)");
        }
        String sql;
        try {
            sql = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body))
                    .toString();
        } catch (CharacterCodingException e) {
            return Response.error(400, "error: request body is not valid UTF-8");
        }
        synchronized (backendLock) {
            return query
                    ? Response.html(HtmlRenderer.fragment(backend.outcomes(sql)))
                    : Response.ok(backend.runScript(sql));
        }
    }

    private boolean originAllowed(HttpExchange exchange) {
        List<String> origins = exchange.getRequestHeaders().get("Origin");
        if (origins == null) {
            return true;
        }
        String ip = "http://" + HOST + ":" + port();
        String name = "http://localhost:" + port();
        return origins.stream().allMatch(o -> ip.equals(o) || name.equals(o));
    }

    private static void send(HttpExchange exchange, Response response) throws IOException {
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", response.contentType());
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        if (response.csp() != null) {
            exchange.getResponseHeaders().set("Content-Security-Policy", response.csp());
        }
        if (response.allow() != null) {
            exchange.getResponseHeaders().set("Allow", response.allow());
        }
        // -1 = bez tijela (0 bi značilo chunked); HEAD ne smije imati tijelo
        if (bytes.length == 0 || "HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(response.status(), -1);
            return;
        }
        exchange.sendResponseHeaders(response.status(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
