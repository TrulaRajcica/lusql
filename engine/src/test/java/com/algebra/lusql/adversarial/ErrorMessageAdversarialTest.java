package com.algebra.lusql.adversarial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import com.algebra.lusql.cli.Repl;
import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.parser.ParseException;
import com.algebra.lusql.parser.Parser;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-806: svaka greška dostupna iz SQL-a, CLI-ja i meta-naredbi ima točno jednu dokumentiranu poruku
 * (engine/docs/ERRORS.md). Pozicije su izvedene ručno iz GRAMMAR.md 'Pozicije': 1-bazirano, svaki znak
 * (i tab i \r) je jedan stupac, \n počinje novi redak.
 */
class ErrorMessageAdversarialTest {

    private static final Path DOC = Path.of("docs/ERRORS.md");

    @TempDir
    Path tmp;

    /** t(id NOT NULL, name, flag), u(id, tid, name), w(code NOT NULL, label), indeks idx_t_id. */
    private static Engine fixture() {
        Engine e = new Engine();
        e.execute("CREATE TABLE t (id INTEGER NOT NULL, name TEXT, flag BOOLEAN)");
        e.execute("CREATE TABLE u (id INTEGER, tid INTEGER, name TEXT)");
        e.execute("CREATE TABLE w (code INTEGER NOT NULL, label TEXT)");
        e.execute("INSERT INTO t VALUES (1, 'a', TRUE), (2, NULL, FALSE)");
        e.execute("INSERT INTO u VALUES (10, 1, 'x')");
        e.execute("INSERT INTO w VALUES (7, 'seven')");
        e.execute("CREATE INDEX idx_t_id ON t(id) USING HASH");
        return e;
    }

    private static String parseMsg(int line, int col, String reason) {
        return "parse error at line " + line + ", column " + col + ": " + reason;
    }

    /** Redoslijed ne smije biti bitan, ali LinkedHashMap čuva čitljiv ispis; ključ je SQL, vrijednost poruka. */
    private static Map<String, String> cases() {
        Map<String, String> m = new LinkedHashMap<>();
        // ---- leksičke greške
        m.put("SELECT @ FROM t", parseMsg(1, 8, "unexpected character: '@'"));
        m.put("SELECT * FROM t WHERE id ! 1", parseMsg(1, 26, "unexpected character: '!'"));
        m.put("SELECT * FROM t WHERE id = - 1", parseMsg(1, 28, "unexpected character: '-'"));
        m.put("SELECT * FROM t WHERE name = 'abc", parseMsg(1, 30, "unterminated string literal"));
        m.put("INSERT INTO t VALUES (12abc)", parseMsg(1, 23, "invalid number: 12abc"));
        m.put("INSERT INTO t VALUES (99999999999999999999)",
                parseMsg(1, 23, "integer literal out of range: 99999999999999999999"));
        // ---- parserske greške
        m.put("FOO", parseMsg(1, 1, "expected statement but found FOO"));
        m.put("", parseMsg(1, 1, "expected statement but found end of input"));
        m.put("SELECT * FROM t WHERE id = 1 = 2", parseMsg(1, 30, "expected end of input but found ="));
        m.put("SELECT * FROM t; SELECT * FROM t", parseMsg(1, 18, "expected end of input but found SELECT"));
        m.put("CREATE t (a INTEGER)", parseMsg(1, 8, "expected TABLE but found t"));
        m.put("DROP t", parseMsg(1, 6, "expected TABLE but found t"));
        m.put("SELECT id t", parseMsg(1, 11, "expected FROM but found t"));
        m.put("DELETE x", parseMsg(1, 8, "expected FROM but found x"));
        m.put("INSERT t VALUES (1)", parseMsg(1, 8, "expected INTO but found t"));
        m.put("INSERT INTO t (id) (1)", parseMsg(1, 20, "expected VALUES but found ("));
        m.put("UPDATE t id = 1", parseMsg(1, 10, "expected SET but found id"));
        m.put("SELECT * FROM t JOIN u WHERE id = 1", parseMsg(1, 24, "expected ON but found WHERE"));
        m.put("SELECT * FROM t INNER u ON t.id = u.id", parseMsg(1, 23, "expected JOIN but found u"));
        m.put("DROP TABLE IF t", parseMsg(1, 15, "expected EXISTS but found t"));
        m.put("ALTER TABLE t DROP COLUMN a", parseMsg(1, 15, "expected ADD but found DROP"));
        m.put("ALTER TABLE t ADD a INTEGER", parseMsg(1, 19, "expected COLUMN but found a"));
        m.put("CREATE TABLE x (a INTEGER NOT)", parseMsg(1, 30, "expected NULL but found )"));
        m.put("SELECT * FROM t WHERE id IS", parseMsg(1, 28, "expected NULL but found end of input"));
        m.put("SELECT * FROM 5", parseMsg(1, 15, "expected identifier but found 5"));
        m.put("SELECT * FROM", parseMsg(1, 14, "expected identifier but found end of input"));
        m.put("CREATE TABLE x (a 5)", parseMsg(1, 19, "expected type name but found 5"));
        m.put("CREATE TABLE x (a DOUBLE)", parseMsg(1, 19, "unknown type: DOUBLE"));
        m.put("INSERT INTO t VALUES (id)", parseMsg(1, 23, "expected literal but found id"));
        m.put("SELECT FROM t", parseMsg(1, 8, "expected column name or * but found FROM"));
        m.put("SELECT 'x' FROM t", parseMsg(1, 8, "expected column name or * but found 'x'"));
        m.put("INSERT INTO t (id name) VALUES (1)", parseMsg(1, 19, "expected , or ) but found name"));
        m.put("INSERT INTO t VALUES (1 2)", parseMsg(1, 25, "expected , or ) but found 2"));
        m.put("CREATE TABLE x (a INTEGER b)", parseMsg(1, 27, "expected , or ) but found b"));
        m.put("SELECT * FROM t WHERE (id = 1", parseMsg(1, 30, "expected ) but found end of input"));
        m.put("CREATE INDEX i ON t (id, name) USING HASH", parseMsg(1, 24, "expected ) but found ,"));
        m.put("INSERT INTO t VALUES 1", parseMsg(1, 22, "expected ( but found 1"));
        m.put("UPDATE t SET id 1", parseMsg(1, 17, "expected = but found 1"));
        m.put("SELECT * FROM t WHERE", parseMsg(1, 22, "expected expression but found end of input"));
        m.put("CREATE INDEX i ON t (id)", parseMsg(1, 25, "expected USING but found end of input"));
        m.put("CREATE INDEX i ON t (id) USING GIN", parseMsg(1, 32, "expected HASH or BTREE but found GIN"));
        m.put("SELECT * FROM t WHERE " + "(".repeat(201) + "1" + ")".repeat(201),
                parseMsg(1, 223, "expression nested too deeply (max 200)"));
        // ---- greške analize
        m.put("SELECT * FROM nope", "no such table: nope");
        m.put("DROP TABLE ghost", "no such table: ghost");
        m.put("INSERT INTO phantom VALUES (1)", "no such table: phantom");
        m.put("ALTER TABLE spectre ADD COLUMN a INTEGER", "no such table: spectre");
        m.put("CREATE INDEX ix_bad ON nosuch (a) USING HASH", "no such table: nosuch");
        m.put("SELECT zzz FROM t", "no such column: zzz");
        m.put("SELECT t.zzz FROM t", "no such column: t.zzz");
        m.put("SELECT * FROM t JOIN u ON t.id = u.nope", "no such column: u.nope");
        m.put("SELECT * FROM t WHERE qqq = 1", "no such column: qqq");
        m.put("INSERT INTO t (id, nocol) VALUES (1, 2)", "no such column: nocol");
        m.put("UPDATE t SET nocol2 = 1", "no such column: nocol2");
        m.put("CREATE INDEX ix_bad ON t (nocol3) USING HASH", "no such column: nocol3");
        m.put("CREATE TABLE t (a INTEGER)", "table already exists: t");
        m.put("CREATE TABLE d (a INTEGER, a TEXT)", "duplicate column: a");
        m.put("ALTER TABLE t ADD COLUMN name TEXT", "duplicate column: name");
        m.put("INSERT INTO t (id, id) VALUES (1, 2)", "duplicate column: id");
        m.put("UPDATE t SET flag = TRUE, flag = FALSE", "duplicate column: flag");
        m.put("SELECT id FROM t JOIN u ON t.id = u.tid", "ambiguous column: id");
        m.put("SELECT x.id FROM t", "no such table or alias: x");
        m.put("SELECT * FROM t a JOIN u a ON a.id = a.tid", "duplicate table alias: a");
        m.put("SELECT * FROM t JOIN t ON t.id = t.id", "duplicate table alias: t");
        m.put("INSERT INTO t VALUES ('a', 'b', TRUE)", "type mismatch: column id is INTEGER but value is TEXT");
        m.put("UPDATE t SET flag = 1", "type mismatch: column flag is BOOLEAN but value is INTEGER");
        m.put("INSERT INTO w VALUES (8, 'ok'), ('bad', 'x')",
                "type mismatch: column code is INTEGER but value is TEXT");
        m.put("SELECT * FROM t WHERE id = 'x'", "type mismatch: cannot compare INTEGER with TEXT");
        m.put("SELECT * FROM t WHERE id", "type mismatch: expected BOOLEAN but got INTEGER");
        m.put("SELECT * FROM t WHERE NOT name", "type mismatch: expected BOOLEAN but got TEXT");
        m.put("INSERT INTO t (name) VALUES ('x')", "null value in non-nullable column: id");
        m.put("UPDATE w SET code = NULL", "null value in non-nullable column: code");
        m.put("INSERT INTO t VALUES (1, 'a')", "value count mismatch: expected 3 values, got 2");
        m.put("INSERT INTO t VALUES (3, 'c', TRUE), (4, 'd', TRUE, 9)",
                "value count mismatch: expected 3 values, got 4");
        m.put("ALTER TABLE t ADD COLUMN extra INTEGER NOT NULL",
                "invalid schema: added column extra must be nullable");
        m.put("CREATE INDEX idx_t_id ON t (id) USING HASH", "index already exists: idx_t_id");
        m.put("DELETE FROM t WHERE t.id = 1", "qualified column references are not supported: t.id");
        return m;
    }

    private static String snapshot(Engine e) {
        StringBuilder sb = new StringBuilder();
        for (String name : e.tableNames()) {
            sb.append(e.schemaSql(name)).append('\n');
            sb.append(e.execute("SELECT * FROM " + name).render()).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ (1) tablica poruka + (4) bez učinka

    @Test
    void everyErrorHasItsExactDistinctMessageAndChangesNothing() {
        Engine e = fixture();
        Map<String, String> cases = cases();
        assertTrue(cases.size() >= 30, "treba barem 30 parova, ima " + cases.size());

        Set<String> distinct = new HashSet<>(cases.values());
        assertEquals(cases.size(), distinct.size(), "poruke moraju biti međusobno različite");

        for (Map.Entry<String, String> c : cases.entrySet()) {
            String before = snapshot(e);
            SqlException ex = assertThrows(SqlException.class, () -> e.execute(c.getKey()),
                    () -> "očekivana greška za: " + abbreviate(c.getKey()));
            assertEquals(c.getValue(), ex.getMessage(), "poruka za: " + abbreviate(c.getKey()));
            assertEquals(before, snapshot(e), "neuspjela naredba promijenila je stanje: " + abbreviate(c.getKey()));
        }
        // indeksi iz neuspjelih CREATE INDEX naredbi nisu ostali registrirani
        assertEquals("OK", e.execute("CREATE INDEX ix_bad ON t (id) USING BTREE").render());
        assertEquals("OK", e.execute("CREATE INDEX i ON t (id) USING BTREE").render());
    }

    @Test
    void messagesAreClearAndFreeOfJavaInternals() {
        Engine e = fixture();
        for (Map.Entry<String, String> c : cases().entrySet()) {
            String msg = assertThrows(SqlException.class, () -> e.execute(c.getKey())).getMessage();
            assertFalse(msg.contains("internal error"), msg);
            assertFalse(msg.contains("java."), msg);
            assertFalse(msg.contains("Exception"), msg);
            assertFalse(msg.contains("com.algebra"), msg);
            // 'null' dolazi samo u dokumentiranoj frazi 'null value in non-nullable column', nikad kao Java null
            String withoutPhrase = msg.replace("null value in non-nullable column", "");
            assertFalse(Pattern.compile("\\bnull\\b").matcher(withoutPhrase).find(), msg);
            assertFalse(msg.isBlank());
        }
    }

    @Test
    void multiRowFailureLeavesNoPartialInsert() {
        Engine e = fixture();
        String before = snapshot(e);
        assertThrows(SqlException.class,
                () -> e.execute("INSERT INTO t VALUES (3, 'c', TRUE), (4, 'd', TRUE, 9)"));
        assertThrows(SqlException.class, () -> e.execute("INSERT INTO w VALUES (8, 'ok'), ('bad', 'x')"));
        assertEquals(before, snapshot(e));
        assertEquals("(2 rows)", lastLine(e.execute("SELECT * FROM t").render()));
    }

    @Test
    void planOnNonSelectAndExplainErrors() {
        Engine e = fixture();
        for (String sql : List.of("DELETE FROM t", "INSERT INTO t VALUES (9, 'z', TRUE)",
                "CREATE TABLE q (a INTEGER)", "DROP TABLE t")) {
            SqlException ex = assertThrows(SqlException.class, () -> e.explain(sql));
            assertEquals("plan is only available for SELECT", ex.getMessage());
        }
        assertEquals("no such table: nope",
                assertThrows(SqlException.class, () -> e.explain("SELECT * FROM nope")).getMessage());
        assertEquals(parseMsg(1, 8, "expected column name or * but found FROM"),
                assertThrows(SqlException.class, () -> e.explain("SELECT FROM t")).getMessage());
        // explain ne mijenja ništa
        assertEquals(2, e.tableNames().stream().filter(n -> n.equals("t") || n.equals("w")).count());
    }

    @Test
    void expectedSemicolonIsOnlyReachableThroughParseAll() {
        ParseException ex = assertThrows(ParseException.class, () -> Parser.parseAll("SELECT * FROM t SELECT"));
        assertEquals(parseMsg(1, 17, "expected ; but found SELECT"), ex.getMessage());
    }

    // ------------------------------------------------------------------ (2) pozicije

    @Test
    void multiLinePositionsAreDerivedByGrammarRules() {
        Map<String, String> m = new LinkedHashMap<>();
        // greška u 3. retku, iza 6 znakova ("WHERE ")
        m.put("SELECT *\nFROM t\nWHERE @", parseMsg(3, 7, "unexpected character: '@'"));
        // 3. redak počinje tokenom koji nedostaje
        m.put("SELECT id,\n  name\nFRM t", parseMsg(3, 1, "expected FROM but found FRM"));
        // 2. redak, uvučen s 4 razmaka
        m.put("INSERT INTO t\n    VALUS (1)", parseMsg(2, 5, "expected VALUES but found VALUS"));
        // 3. redak: "    name 'x'" -> name u stupcu 5, string u stupcu 10
        m.put("UPDATE t\nSET id = 1,\n    name 'x'", parseMsg(3, 10, "expected = but found 'x'"));
        // kraj ulaza: iza zadnjeg znaka; iza završnog \n to je početak novog retka
        m.put("SELECT * FROM t WHERE id =", parseMsg(1, 27, "expected expression but found end of input"));
        m.put("SELECT * FROM t WHERE id =\n", parseMsg(2, 1, "expected expression but found end of input"));
        m.put("SELECT *\nFROM t\nWHERE id =", parseMsg(3, 11, "expected expression but found end of input"));
        // tab je jedan stupac
        m.put("SELECT\t@", parseMsg(1, 8, "unexpected character: '@'"));
        m.put("\tSELECT @", parseMsg(1, 9, "unexpected character: '@'"));
        m.put("SELECT\t*\n\t\tFROM t WHERE\t@", parseMsg(2, 16, "unexpected character: '@'"));
        // \r je jedan stupac u svom retku; \n počinje novi redak
        m.put("SELECT\r@", parseMsg(1, 8, "unexpected character: '@'"));
        m.put("SELECT *\r\nFROM t\r\nWHERE @", parseMsg(3, 7, "unexpected character: '@'"));
        m.put("SELECT * FROM t WHERE\r", parseMsg(1, 23, "expected expression but found end of input"));
        // string preko dva retka: iza njega brojanje nastavlja u 2. retku
        m.put("SELECT * FROM t WHERE name = 'a\nb' @", parseMsg(2, 4, "unexpected character: '@'"));
        // nezatvoren string javlja poziciju početnog apostrofa, ne kraja
        m.put("SELECT *\nFROM t\nWHERE name = 'abc\ndef", parseMsg(3, 14, "unterminated string literal"));
        // komentar ispred naredbe broji se u poziciju
        m.put("-- komentar\nSELECT * FORM t", parseMsg(2, 10, "expected FROM but found FORM"));
        m.put("-- a\n-- b\n\nSELECT * FORM t", parseMsg(4, 10, "expected FROM but found FORM"));

        Engine e = fixture();
        for (Map.Entry<String, String> c : m.entrySet()) {
            SqlException ex = assertThrows(SqlException.class, () -> e.execute(c.getKey()),
                    () -> "očekivana greška za: " + abbreviate(c.getKey()));
            assertEquals(c.getValue(), ex.getMessage(), "poruka za: " + abbreviate(c.getKey()));
        }
    }

    // ------------------------------------------------------------------ (3) script mode i REPL

    private static final String SCRIPT_AFTER_COMMENT =
            "-- note\nSELECT * FORM a;\nCREATE TABLE a (x INTEGER);\nSELECT * FROM a;\n";
    private static final String SCRIPT_AFTER_STATEMENTS =
            "CREATE TABLE a (x INTEGER);\nINSERT INTO a VALUES (1);\n  SELECT * FORM a;\nSELECT x FROM a;\n";
    private static final String SCRIPT_COMMENT_AFTER_STATEMENTS =
            "CREATE TABLE a (x INTEGER);\nINSERT INTO a VALUES (1);\n-- c1\n-- c2\nSELECT * FORM a;\nSELECT x FROM a\n";

    @Test
    void scriptModePositionsAreRelativeToThePieceAndExecutionContinues() {
        assertEquals(
                "error: parse error at line 2, column 10: expected FROM but found FORM\n"
                        + "OK\nx\n-\n(0 rows)\n",
                ScriptRunner.runScript(new Engine(), SCRIPT_AFTER_COMMENT));
        assertEquals(
                "OK\n1 row inserted\n"
                        + "error: parse error at line 1, column 10: expected FROM but found FORM\n"
                        + "x\n-\n1\n(1 row)\n",
                ScriptRunner.runScript(new Engine(), SCRIPT_AFTER_STATEMENTS));
        assertEquals(
                "OK\n1 row inserted\n"
                        + "error: parse error at line 3, column 10: expected FROM but found FORM\n"
                        + "x\n-\n1\n(1 row)\n",
                ScriptRunner.runScript(new Engine(), SCRIPT_COMMENT_AFTER_STATEMENTS));
    }

    private static String runRepl(String input) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        new Repl(new BufferedReader(new StringReader(input)), ps).run();
        return bos.toString(StandardCharsets.UTF_8);
    }

    @Test
    void replPositionsAreRelativeToThePieceAndExecutionContinues() throws IOException {
        String out = runRepl(SCRIPT_AFTER_COMMENT);
        int err = out.indexOf("error: parse error at line 2, column 10: expected FROM but found FORM\n");
        assertTrue(err >= 0, out);
        assertTrue(out.indexOf("OK\n", err) > err, out);
        assertTrue(out.indexOf("(0 rows)", err) > err, out);

        out = runRepl(SCRIPT_AFTER_STATEMENTS);
        err = out.indexOf("error: parse error at line 1, column 10: expected FROM but found FORM\n");
        assertTrue(out.indexOf("1 row inserted") >= 0 && out.indexOf("1 row inserted") < err, out);
        assertTrue(out.indexOf("(1 row)", err) > err, out);

        out = runRepl(SCRIPT_COMMENT_AFTER_STATEMENTS);
        err = out.indexOf("error: parse error at line 3, column 10: expected FROM but found FORM\n");
        assertTrue(err > out.indexOf("1 row inserted"), out);
        assertTrue(out.indexOf("(1 row)", err) > err, out);
    }

    @Test
    void replMultiLineStatementKeepsLineAndColumn() throws IOException {
        String out = runRepl("SELECT *\nFROM a\nWHERE @;\n");
        assertTrue(out.contains("error: parse error at line 3, column 7: unexpected character: '@'\n"), out);
    }

    // ------------------------------------------------------------------ CLI i meta-naredbe

    private static String cli(String[] args, String stdin, int[] code) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        code[0] = Main.run(args, new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)), ps);
        return bos.toString(StandardCharsets.UTF_8);
    }

    @Test
    void cliAndMetaCommandMessages() throws IOException {
        int[] code = new int[1];
        assertEquals("usage: lusql [--data <dir>] [script.sql]\n", cli(new String[] {"a", "b"}, "", code));
        assertEquals(2, code[0]);
        assertEquals("usage: lusql [--data <dir>] [script.sql]\n", cli(new String[] {"--data"}, "", code));
        assertEquals(2, code[0]);

        Path missing = tmp.resolve("nema.sql");
        assertEquals("error: cannot read file: " + missing + "\n", cli(new String[] {missing.toString()}, "", code));
        assertEquals(1, code[0]);

        Path file = tmp.resolve("plain.txt");
        Files.writeString(file, "x");
        String out = cli(new String[] {"--data", file.toString()}, "", code);
        assertTrue(out.startsWith("error: cannot open database: "), out);
        assertEquals(1, code[0]);

        out = cli(new String[0],
                ".schema\n.plan\n.plan   \n.foo\n.schema nope\n.plan DELETE FROM x;\n"
                        + ".plan SELECT * FROM nope\n.exit\n", code);
        for (String expected : List.of(
                "error: usage: .schema <table>\n",
                "error: usage: .plan <select>\n",
                "error: unknown command: .foo\n",
                "error: no such table: nope\n",
                "error: plan is only available for SELECT\n")) {
            assertTrue(out.contains(expected), expected + " u:\n" + out);
        }
        assertFalse(out.contains("internal error"), out);
        // .plan bez argumenta i s razmacima daje istu poruku upotrebe
        assertEquals(2, count(out, "error: usage: .plan <select>\n"), out);
        // .plan nepostojeće tablice daje istu poruku kao SELECT
        assertEquals(2, count(out, "error: no such table: nope\n"), out);
    }

    // ------------------------------------------------------------------ (5) dokument

    private static String doc() throws IOException {
        return Files.readString(DOC, StandardCharsets.UTF_8);
    }

    private static String section(String doc, String heading) {
        String marker = "\n## " + heading + "\n";
        int start = doc.indexOf(marker);
        assertTrue(start >= 0, "nedostaje naslov '## " + heading + "'");
        int from = start + marker.length();
        int end = doc.indexOf("\n## ", from);
        return end < 0 ? doc.substring(from) : doc.substring(from, end);
    }

    /** Prvi `backtick` raspon svake stavke popisa ("- `...`"). */
    private static List<String> templates(String body) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("(?m)^- `([^`]+)`").matcher(body);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    private static Pattern toRegex(String template) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("<[^>]*>").matcher(template);
        int last = 0;
        while (m.find()) {
            sb.append(Pattern.quote(template.substring(last, m.start()))).append(".+");
            last = m.end();
        }
        sb.append(Pattern.quote(template.substring(last)));
        return Pattern.compile(sb.toString(), Pattern.DOTALL);
    }

    @Test
    void documentHasAllSixHeadings() throws IOException {
        String d = doc();
        for (String h : List.of("Format", "Leksičke i parserske greške", "Greške analize",
                "Greške izvršavanja i pohrane", "CLI i meta-naredbe", "Pozicije")) {
            assertTrue(d.contains("\n## " + h + "\n"), "nedostaje '## " + h + "'");
        }
        String format = section(d, "Format");
        assertTrue(format.contains("SqlException.getMessage()"));
        assertTrue(format.contains("`error: `"));
        String pozicije = section(d, "Pozicije");
        assertTrue(pozicije.contains("parse error at line L, column C: <razlog>"));
        assertTrue(pozicije.contains("S-409"));
    }

    @Test
    void everyTableMessageMatchesATemplateAndEveryReachableTemplateIsCovered() throws IOException {
        String d = doc();
        List<String> parser = templates(section(d, "Leksičke i parserske greške"));
        List<String> analysis = templates(section(d, "Greške analize"));
        List<String> runtime = templates(section(d, "Greške izvršavanja i pohrane"));
        assertFalse(parser.isEmpty());
        assertFalse(analysis.isEmpty());
        assertFalse(runtime.isEmpty());

        List<Pattern> all = new ArrayList<>();
        for (String t : parser) {
            all.add(toRegex(t));
        }
        for (String t : analysis) {
            all.add(toRegex(t));
        }
        for (String t : runtime) {
            all.add(toRegex(t));
        }

        Set<String> messages = new HashSet<>(cases().values());
        for (String msg : messages) {
            assertTrue(all.stream().anyMatch(p -> p.matcher(msg).matches()),
                    "poruka nema predložak u ERRORS.md: " + msg);
        }

        // predlošci iz GRAMMAR.md 'Greške' i sve analyzer poruke moraju postojati u dokumentu
        for (String reason : List.of("expected statement but found", "expected end of input but found",
                "expected ; but found", "expected TABLE but found", "expected ON but found",
                "expected JOIN but found", "expected identifier but found", "expected type name but found",
                "unknown type: ", "expected literal but found", "expected column name or * but found",
                "expected , or ) but found", "expected ) but found", "expected = but found",
                "expected expression but found", "expected NULL but found", "expected USING but found",
                "expected HASH or BTREE but found", "expression nested too deeply (max 200)",
                "unexpected character: '", "unterminated string literal", "invalid number: ",
                "integer literal out of range: ")) {
            assertTrue(parser.stream().anyMatch(t -> t.contains(reason)), "nedostaje predložak: " + reason);
        }
        for (String phrase : List.of("no such table: ", "no such column: ", "table already exists: ",
                "duplicate column: ", "ambiguous column: ", "no such table or alias: ",
                "duplicate table alias: ", "type mismatch: column ", "type mismatch: cannot compare ",
                "type mismatch: expected BOOLEAN but got ", "null value in non-nullable column: ",
                "value count mismatch: ", "invalid schema: added column ", "index already exists: ",
                "qualified column references are not supported: ")) {
            assertTrue(analysis.stream().anyMatch(t -> t.startsWith(phrase)), "nedostaje predložak: " + phrase);
        }
        assertTrue(runtime.contains("plan is only available for SELECT"));
        assertTrue(runtime.contains("statement too complex"));

        // svaki predložak dostupan iz SQL-a pokriven je barem jednom porukom iz tablice
        Set<String> notReachableFromSql = Set.of(
                "parse error at line <L>, column <C>: expected ; but found <x>");
        for (String t : parser) {
            if (notReachableFromSql.contains(t)) {
                continue;
            }
            Pattern p = toRegex(t);
            assertTrue(messages.stream().anyMatch(msg -> p.matcher(msg).matches()),
                    "predložak nije pokriven testom: " + t);
        }
        for (String t : analysis) {
            Pattern p = toRegex(t);
            assertTrue(messages.stream().anyMatch(msg -> p.matcher(msg).matches()),
                    "predložak nije pokriven testom: " + t);
        }
    }

    @Test
    void cliTemplatesAreDocumented() throws IOException {
        List<String> cli = templates(section(doc(), "CLI i meta-naredbe"));
        for (String expected : List.of(
                "usage: lusql [--data <dir>] [script.sql]",
                "error: usage: .schema <table>",
                "error: usage: .plan <select>",
                "error: unknown command: <cmd>",
                "error: cannot read file: <path>",
                "error: cannot open database: <poruka>")) {
            assertTrue(cli.contains(expected), "nedostaje u CLI odjeljku: " + expected);
        }
    }

    // ------------------------------------------------------------------ pomoćno

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
            n++;
        }
        return n;
    }

    private static String lastLine(String s) {
        return s.substring(s.lastIndexOf('\n') + 1);
    }

    private static String abbreviate(String s) {
        String one = s.replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r");
        return one.length() > 80 ? one.substring(0, 80) + "..." : one;
    }
}
