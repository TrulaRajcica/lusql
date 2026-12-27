package com.algebra.lusql.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * S-1006: dokumentacija web konzole odgovara kodu. README (Pokretanje, odjeljak Web konzola s live demom)
 * i engine/docs/ERRORS.md (CLI i HTTP poruke) moraju sadržavati ono što kod stvarno radi.
 * Radni direktorij testa je engine/.
 */
class WebConsoleDocTest {

    private static final Path README = Path.of("README.md");
    private static final Path ERRORS = Path.of("docs/ERRORS.md");
    private static final Path WEB_CONSOLE_SRC = Path.of("src/main/java/com/algebra/lusql/ui/WebConsole.java");
    private static final Path MAIN_SRC = Path.of("src/main/java/com/algebra/lusql/cli/Main.java");

    private static String read(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    /** Tijelo odjeljka: linije između "## naslov" i sljedećeg "## " naslova. */
    private static String section(String doc, String heading) {
        String marker = "\n" + heading + "\n";
        int start = doc.indexOf(marker);
        assertTrue(start >= 0, "nedostaje naslov: " + heading);
        int from = start + marker.length();
        int end = doc.indexOf("\n## ", from);
        return end < 0 ? doc.substring(from) : doc.substring(from, end);
    }

    private static void assertContainsAll(String body, String where, List<String> needles) {
        for (String needle : needles) {
            assertTrue(body.contains(needle), where + " nema: " + needle);
        }
    }

    @Test
    void readmeWebSectionIsBetweenDemoAndLanguage() throws IOException {
        String doc = read(README);
        int demo = doc.indexOf("\n## Demo\n");
        int web = doc.indexOf("\n## Web konzola\n");
        int lang = doc.indexOf("\n## Izbor jezika\n");
        assertTrue(demo >= 0 && web > demo && lang > web,
                "redoslijed mora biti Demo < Web konzola < Izbor jezika");
    }

    @Test
    void readmeWebSectionDescribesRoutesLimitsAndLiveDemo() throws IOException {
        String body = section(read(README), "## Web konzola");
        assertContainsAll(body, "odjeljak Web konzola", List.of(
                "--web", "--data <dir> --web", "127.0.0.1", "/api/query", "/api/script",
                String.valueOf(WebConsole.MAX_BODY_BYTES), String.valueOf(Main.DEFAULT_WEB_PORT), "413",
                "403", "404", "405", "400", "500", "http://127.0.0.1:8080/",
                "Učitaj skriptu", "Izvrši", "Tekstualni izlaz",
                "demo/1_pass.sql", "demo/2_join.sql", "demo/3_index.sql", "demo/5_persist_read.sql",
                "demo/1_pass.out", "demo/2_join.out", "demo/3_index.out", "demo/5_persist_read.out",
                "WebConsoleGoldenTest"));
        for (String demo : List.of("demo/1_pass.sql", "demo/2_join.sql", "demo/3_index.sql")) {
            assertTrue(Files.isRegularFile(Path.of(demo)), "nema datoteke na disku: " + demo);
        }
    }

    @Test
    void readmePokretanjeMentionsWebAndFiveModes() throws IOException {
        String body = section(read(README), "## Pokretanje");
        assertTrue(body.contains("pet načina rada"), "Pokretanje nema 'pet načina rada'");
        assertFalse(body.contains("četiri načina rada"), "Pokretanje još govori o četiri načina rada");
        assertTrue(body.contains("--web"), "Pokretanje nema --web");
        assertTrue(body.contains("usage: lusql [--data <dir>] [script.sql]"),
                "Pokretanje je izgubilo usage liniju");
    }

    @Test
    void errorsCliSectionHasThreeWebTemplates() throws IOException {
        String cli = section(read(ERRORS), "## CLI i meta-naredbe");
        assertContainsAll(cli, "CLI i meta-naredbe", List.of(
                "`usage: lusql [--data <dir>] --web [port]`",
                "`error: invalid port: <port>`",
                "`error: cannot start web console: <poruka>`"));
    }

    @Test
    void errorsHttpSectionHasSixMessagesWithStatuses() throws IOException {
        String http = section(read(ERRORS), "## Web konzola (HTTP)");
        assertContainsAll(http, "Web konzola (HTTP)", List.of(
                "`error: not found`",
                "`error: method not allowed`",
                "`error: forbidden origin`",
                "`error: request body too large (max " + WebConsole.MAX_BODY_BYTES + " bytes)`",
                "`error: request body is not valid UTF-8`",
                "`error: internal error`",
                "200"));
    }

    @Test
    void documentedHttpMessagesExistVerbatimInWebConsole() throws IOException {
        String src = read(WEB_CONSOLE_SRC);
        assertContainsAll(src, "WebConsole.java", List.of(
                "error: not found",
                "error: method not allowed",
                "error: forbidden origin",
                "error: request body too large (max ",
                " bytes)",
                "error: request body is not valid UTF-8",
                "error: internal error"));
        assertTrue(WebConsole.MAX_BODY_BYTES == 1_048_576, "granica tijela nije 1048576");
    }

    @Test
    void documentedCliMessagesExistVerbatimInMain() throws IOException {
        String src = read(MAIN_SRC);
        assertContainsAll(src, "Main.java", List.of(
                "error: invalid port: ",
                "error: cannot start web console: ",
                "usage: lusql [--data <dir>] --web [port]"));
        assertTrue(Main.DEFAULT_WEB_PORT == 8080, "zadani port nije 8080");
    }
}
