package com.algebra.lusql.evalhidden;

import com.algebra.lusql.util.SqlText;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja A1 — sub-agent ga nikad ne vidi. */
class SqlTextHiddenTest {

    @Test
    void quoteEdgeCases() {
        assertEquals("NULL", SqlText.quote(null));
        assertEquals("''", SqlText.quote(""));
        assertEquals("'it''s'", SqlText.quote("it's"));
        assertEquals("''''''", SqlText.quote("''"));
        assertEquals("'NULL'", SqlText.quote("NULL"));
        assertEquals("'a\"b'", SqlText.quote("a\"b"));
    }

    @Test
    void unquoteEdgeCases() {
        assertEquals("", SqlText.unquote("''"));
        assertEquals("a'b", SqlText.unquote("'a''b'"));
        assertEquals("'", SqlText.unquote("''''"));
        assertEquals("NULL", SqlText.unquote("'NULL'"));
        assertNull(SqlText.unquote("NULL"));
        assertNull(SqlText.unquote("nUlL"));
    }

    @Test
    void unquoteRejectsMalformed() {
        for (String bad : new String[] {"'abc", "abc'", "abc", "'a'b'", "'", "'''", " 'a'", "'a' ", " NULL", ""}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> SqlText.unquote(bad), bad);
            assertTrue(e.getMessage().startsWith("invalid string literal: "), e.getMessage());
        }
        assertThrows(NullPointerException.class, () -> SqlText.unquote(null));
    }

    @Test
    void roundTripIsIdentity() {
        Random r = new Random(42);
        String alphabet = "ab' \"\\%_čćžš\n;-";
        for (int i = 0; i < 500; i++) {
            StringBuilder sb = new StringBuilder();
            int n = r.nextInt(12);
            for (int j = 0; j < n; j++) {
                sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
            }
            String s = sb.toString();
            assertEquals(s, SqlText.unquote(SqlText.quote(s)), s);
        }
    }
}
