package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.Main;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Golden razine 4 mora biti bajt-identičan stvarnom izlazu, bez normalizacije. */
class IndexTierBytesTest {
    private static final String SQL = "src/test/sql/index_tier.sql";
    private static final String OUT = "src/test/sql/index_tier.out";

    @Test
    void goldenIsByteIdenticalToScriptOutput() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        PrintStream ps = new PrintStream(bos, true, StandardCharsets.UTF_8);
        int code = Main.run(new String[] {SQL}, new ByteArrayInputStream(new byte[0]), ps);
        ps.flush();
        assertEquals(0, code);
        byte[] golden = Files.readAllBytes(Path.of(OUT));
        byte[] actual = bos.toByteArray();
        if (!java.util.Arrays.equals(golden, actual)) {
            assertEquals(new String(golden, StandardCharsets.UTF_8),
                    new String(actual, StandardCharsets.UTF_8));
        }
        assertArrayEquals(golden, actual);
    }

    @Test
    void goldenHasNoCarriageReturnAndSingleTrailingNewline() throws Exception {
        byte[] golden = Files.readAllBytes(Path.of(OUT));
        for (byte b : golden) {
            assertFalse(b == '\r', "golden must not contain \\r");
        }
        assertTrue(golden.length >= 2);
        assertEquals('\n', golden[golden.length - 1]);
        assertFalse(golden[golden.length - 2] == '\n', "exactly one trailing newline");
    }
}
