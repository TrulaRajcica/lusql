package com.algebra.lusql.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class WebConsoleHtmlTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String HTML_TYPE = "text/html; charset=utf-8";

    private static final String SCRIPT = "CREATE TABLE t (id INTEGER, v TEXT, f BOOLEAN);\n"
            + "INSERT INTO t VALUES (1,'<script>alert(1)</script> & co',TRUE),(2,NULL,FALSE);\n"
            + "SELECT * FROM t WHERE id = 1;\n"
            + "SELECT * FROM t WHERE id = 2;\n"
            + "UPDATE t SET f = TRUE WHERE id = 2;\n"
            + "DELETE FROM t WHERE id = 9;\n";

    private static final String EXPECTED = """
            <section class="result">
            <pre class="stmt">CREATE TABLE t (id INTEGER, v TEXT, f BOOLEAN)</pre>
            <p class="ok">OK</p>
            </section>
            <section class="result">
            <pre class="stmt">INSERT INTO t VALUES (1,&#39;&lt;script&gt;alert(1)&lt;/script&gt; &amp; co&#39;,TRUE),(2,NULL,FALSE)</pre>
            <p class="affected">2 rows inserted</p>
            </section>
            <section class="result">
            <pre class="stmt">SELECT * FROM t WHERE id = 1</pre>
            <table><thead><tr><th>id</th><th>v</th><th>f</th></tr></thead><tbody><tr><td>1</td><td>&lt;script&gt;alert(1)&lt;/script&gt; &amp; co</td><td>TRUE</td></tr></tbody></table>
            <p class="rows">(1 row)</p>
            </section>
            <section class="result">
            <pre class="stmt">SELECT * FROM t WHERE id = 2</pre>
            <table><thead><tr><th>id</th><th>v</th><th>f</th></tr></thead><tbody><tr><td>2</td><td class="null">NULL</td><td>FALSE</td></tr></tbody></table>
            <p class="rows">(1 row)</p>
            </section>
            <section class="result">
            <pre class="stmt">UPDATE t SET f = TRUE WHERE id = 2</pre>
            <p class="affected">1 row updated</p>
            </section>
            <section class="result">
            <pre class="stmt">DELETE FROM t WHERE id = 9</pre>
            <p class="affected">0 rows deleted</p>
            </section>
            """;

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

    private static HttpRequest.Builder request(WebConsole c, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + c.port() + path))
                .timeout(TIMEOUT);
    }

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpRequest.Builder query(WebConsole c, String sql) {
        return request(c, "/api/query")
                .POST(HttpRequest.BodyPublishers.ofString(sql, StandardCharsets.UTF_8));
    }

    private static String header(HttpResponse<String> r, String name) {
        return r.headers().firstValue(name).orElse(null);
    }

    @Test
    void escape() {
        assertEquals("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt; &amp; &quot;q&quot;",
                HtmlRenderer.escape("<script>alert('x')</script> & \"q\""));
        assertEquals("a&amp;amp;b", HtmlRenderer.escape("a&amp;b"));
        assertEquals("Čakovec ☃", HtmlRenderer.escape("Čakovec ☃"));
        assertEquals("", HtmlRenderer.escape(null));
    }

    @Test
    void fragmentForScript() {
        String html = HtmlRenderer.fragment(ScriptRunner.outcomes(new Engine(), SCRIPT));
        assertEquals(EXPECTED, html);
        assertFalse(html.contains("<script"));
        assertEquals("<p class=\"empty\">Nema naredbi.</p>\n", HtmlRenderer.fragment(List.of()));
    }

    @Test
    void errorMessagesAreEscaped() {
        assertEscapedError("SELECT & FROM t", "&", "'");
        assertEscapedError("SELECT * FROM <", "<");
    }

    private static void assertEscapedError(String statement, String... mustContain) {
        SqlException e = assertThrows(SqlException.class, () -> new Engine().execute(statement));
        String message = e.getMessage();
        for (String part : mustContain) {
            assertTrue(message.contains(part), message);
        }
        String html = HtmlRenderer.fragment(ScriptRunner.outcomes(new Engine(), statement + ";"));
        assertEquals("<section class=\"result\">\n<pre class=\"stmt\">" + HtmlRenderer.escape(statement)
                + "</pre>\n<p class=\"error\">" + HtmlRenderer.escape("error: " + message)
                + "</p>\n</section>\n", html);
        assertFalse(html.contains(message), html);
        assertFalse(html.contains(statement), html);
    }

    @Test
    void planIsEscaped() {
        String setup = "CREATE TABLE t (id INTEGER, v TEXT); CREATE INDEX i ON t(v) USING HASH;";
        String select = "SELECT * FROM t WHERE v = '<a&>'";
        Engine reference = new Engine();
        ScriptRunner.outcomes(reference, setup);
        String plan = reference.explain(select);
        assertTrue(plan.contains("└─ ") && plan.contains("'<a&>'"), plan);

        Engine engine = new Engine();
        ScriptRunner.outcomes(engine, setup);
        String html = HtmlRenderer.fragment(ScriptRunner.outcomes(engine, ".plan " + select + ";"));
        assertEquals("<section class=\"result\">\n<pre class=\"stmt\">"
                + HtmlRenderer.escape(".plan " + select) + "</pre>\n<pre class=\"plan\">"
                + HtmlRenderer.escape(plan) + "</pre>\n</section>\n", html);
        assertTrue(html.contains("└─ "), html);
        assertTrue(html.contains("&#39;&lt;a&amp;&gt;&#39;"), html);
        assertFalse(html.contains("<a&>"), html);
    }

    @Test
    void page() throws Exception {
        WebConsole c = start();
        HttpResponse<String> r = send(request(c, "/").GET());
        assertEquals(200, r.statusCode());
        assertEquals(HTML_TYPE, header(r, "Content-Type"));
        assertEquals(WebConsole.PAGE_CSP, header(r, "Content-Security-Policy"));
        assertEquals("nosniff", header(r, "X-Content-Type-Options"));
        assertEquals("no-store", header(r, "Cache-Control"));
        assertEquals(ConsolePage.HTML, r.body());
        for (String needed : List.of("id=\"sql\"", "type=\"file\"", "id=\"results\"",
                "/api/query", "/api/script")) {
            assertTrue(r.body().contains(needed), needed);
        }
        for (String banned : List.of("http://", "https://", "src=", "<link", "@import", "url(")) {
            assertFalse(r.body().contains(banned), banned);
        }

        HttpResponse<String> post = send(request(c, "/").POST(HttpRequest.BodyPublishers.ofString("x")));
        assertEquals(405, post.statusCode());
        assertEquals("GET", header(post, "Allow"));
        assertEquals(404, send(request(c, "/index.html").GET()).statusCode());
    }

    @Test
    void apiQuery() throws Exception {
        WebConsole c = start();
        HttpResponse<String> r = send(query(c, SCRIPT));
        assertEquals(200, r.statusCode());
        assertEquals(HTML_TYPE, header(r, "Content-Type"));
        assertEquals("nosniff", header(r, "X-Content-Type-Options"));
        assertEquals("no-store", header(r, "Cache-Control"));
        assertEquals(HtmlRenderer.fragment(ScriptRunner.outcomes(new Engine(), SCRIPT)), r.body());
        assertFalse(r.body().contains("<script"));

        HttpResponse<String> get = send(request(c, "/api/query").GET());
        assertEquals(405, get.statusCode());
        assertEquals("POST", header(get, "Allow"));

        assertEquals(403, send(query(c, SCRIPT).header("Origin", "http://evil.example")).statusCode());

        byte[] over = new byte[WebConsole.MAX_BODY_BYTES + 1];
        Arrays.fill(over, (byte) ' ');
        assertEquals(413, send(request(c, "/api/query")
                .POST(HttpRequest.BodyPublishers.ofByteArray(over))).statusCode());

        HttpResponse<String> invalid = send(request(c, "/api/query")
                .POST(HttpRequest.BodyPublishers.ofByteArray(new byte[] {(byte) 0xC3, (byte) 0x28})));
        assertEquals(400, invalid.statusCode());
    }
}
