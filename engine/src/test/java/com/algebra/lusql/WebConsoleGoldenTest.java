package com.algebra.lusql;

import static com.algebra.lusql.JoinTierGoldenTest.normalize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.StatementSplitter;
import com.algebra.lusql.ui.WebConsole;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Golden skripte Pass-&gt;4 poslane kroz web konzolu preko HTTP-a. */
@Timeout(60)
class WebConsoleGoldenTest {
    private static final Pattern COUNT_LINE = Pattern.compile("\\(\\d+ rows?\\)");

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static String script(String tier) throws IOException {
        return read("src/test/sql/" + tier + ".sql");
    }

    private static String golden(String tier) throws IOException {
        return read("src/test/sql/" + tier + ".out");
    }

    /** Svaki poziv dobiva svježi engine i server jer skripte stvaraju iste tablice. */
    private static HttpResponse<String> post(String path, String body) throws Exception {
        try (WebConsole console = WebConsole.start(new Engine(), 0);
                HttpClient client = HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(10))
                        .build()) {
            HttpRequest request = HttpRequest.newBuilder(console.uri().resolve(path))
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        }
    }

    private static String text(String tier) throws Exception {
        HttpResponse<String> response = post("api/script", script(tier));
        assertEquals(200, response.statusCode());
        assertFalse(response.body().contains("internal error"), tier);
        return response.body();
    }

    private static int occurrences(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    /** Zajedničke provjere HTML prikaza; vraća tijelo za dodatne provjere. */
    private static String checkHtml(String tier) throws Exception {
        String script = script(tier);
        String golden = golden(tier);
        HttpResponse<String> response = post("api/query", script);
        assertEquals(200, response.statusCode());
        assertEquals("text/html; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(null));
        String html = response.body();
        assertFalse(html.contains("internal error"), tier);

        int statements = StatementSplitter.split(script).size();
        long errors = golden.lines().filter(l -> l.startsWith("error: ")).count();
        long tables = golden.lines().filter(l -> COUNT_LINE.matcher(l).matches()).count();
        assertTrue(statements > 0, "empty script: " + tier);
        assertTrue(tables > 0, "no result tables in golden: " + tier);
        assertEquals(statements, occurrences(html, "<section class=\"result\">"), "sections " + tier);
        assertEquals(errors, occurrences(html, "<p class=\"error\">"), "errors " + tier);
        assertEquals(tables, occurrences(html, "<table>"), "tables " + tier);
        assertEquals(tables, occurrences(html, "<p class=\"rows\">"), "row counts " + tier);
        return html;
    }

    private static long planStatements(String script) {
        long plans = 0;
        for (String piece : StatementSplitter.split(script)) {
            StringBuilder code = new StringBuilder();
            for (String line : piece.split("\n")) {
                if (!line.strip().startsWith("--")) {
                    code.append(line).append('\n');
                }
            }
            if (code.toString().strip().startsWith(".plan")) {
                plans++;
            }
        }
        return plans;
    }

    @Test
    void passTierTextMatchesGolden() throws Exception {
        assertEquals(golden("pass_tier").strip(), text("pass_tier").strip());
    }

    @Test
    void joinTierTextMatchesGolden() throws Exception {
        assertEquals(normalize(golden("join_tier")).strip(), normalize(text("join_tier")).strip());
    }

    @Test
    void indexTierTextMatchesGolden() throws Exception {
        assertEquals(normalize(golden("index_tier")).strip(), normalize(text("index_tier")).strip());
    }

    @Test
    void passTierHtmlShowsEveryResultAndError() throws Exception {
        checkHtml("pass_tier");
    }

    @Test
    void joinTierHtmlShowsEveryResultAndError() throws Exception {
        checkHtml("join_tier");
    }

    @Test
    void indexTierHtmlShowsEveryResultErrorAndPlan() throws Exception {
        String html = checkHtml("index_tier");
        long plans = planStatements(script("index_tier"));
        assertTrue(plans >= 8, ".plan statements: " + plans);
        assertEquals(plans, occurrences(html, "<pre class=\"plan\">"));
    }

    @Test
    void uiLayerUsesOnlyTheFacade() throws Exception {
        List<Path> sources;
        try (Stream<Path> walk = Files.walk(Path.of("src/main/java/com/algebra/lusql/ui"))) {
            sources = walk.filter(p -> p.toString().endsWith(".java")).toList();
        }
        assertFalse(sources.isEmpty(), "no ui sources found");

        List<String> allowed = List.of(
                "com.algebra.lusql.engine.Engine;",
                "com.algebra.lusql.cli.ScriptRunner",
                "com.algebra.lusql.executor.Result");
        List<String> forbidden = List.of(
                "com.algebra.lusql.parser",
                "com.algebra.lusql.lexer",
                "com.algebra.lusql.analyzer",
                "com.algebra.lusql.catalog",
                "com.algebra.lusql.storage",
                "com.algebra.lusql.index",
                "com.algebra.lusql.planner",
                "StatementSplitter");
        Pattern importLine = Pattern.compile("^\\s*import\\s+(?:static\\s+)?(com\\.algebra\\.lusql\\..*)$");

        for (Path source : sources) {
            String code = Files.readString(source, StandardCharsets.UTF_8);
            code.lines().forEach(line -> {
                var m = importLine.matcher(line);
                if (m.matches()) {
                    assertTrue(allowed.stream().anyMatch(a -> m.group(1).startsWith(a)),
                            source + " imports " + m.group(1));
                }
            });
            for (String bad : forbidden) {
                assertFalse(code.contains(bad), source + " mentions " + bad);
            }
        }
    }
}
