package com.algebra.lusql.evalhidden;

import com.algebra.lusql.catalog.Bool3;
import com.algebra.lusql.executor.Like;
import java.time.Duration;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja A3 — sub-agent ga nikad ne vidi. */
class LikeHiddenTest {

    private static void yes(String v, String p) {
        assertEquals(Bool3.TRUE, Like.matches(v, p), v + " LIKE " + p);
    }

    private static void no(String v, String p) {
        assertEquals(Bool3.FALSE, Like.matches(v, p), v + " NOT LIKE " + p);
    }

    @Test
    void nullsAreUnknown() {
        assertEquals(Bool3.UNKNOWN, Like.matches(null, "a"));
        assertEquals(Bool3.UNKNOWN, Like.matches("a", null));
        assertEquals(Bool3.UNKNOWN, Like.matches(null, null));
        assertEquals(Bool3.UNKNOWN, Like.matches(null, "%"));
    }

    @Test
    void wildcards() {
        yes("abc", "a%");
        yes("abc", "%c");
        yes("abc", "%b%");
        yes("aXbXc", "a%c");
        yes("abcbc", "%bc");
        yes("", "%");
        yes("", "%%");
        no("", "_");
        yes("abc", "a_c");
        no("abc", "a_");
        no("ab", "a_c");
        yes("1000", "100%");
        yes("a%c", "a%c");
        yes("mississippi", "%iss%ppi");
        no("mississippi", "%iss%ppx");
    }

    @Test
    void regexMetacharactersAreLiteral() {
        no("abc", "a.c");
        yes("a.c", "a.c");
        yes("[a]", "[a]");
        no("a", "[a]");
        yes("a+b", "a+b");
        no("aab", "a+b");
        yes("a\\b", "a\\b");
        yes("^$", "^$");
        yes("(x)|y", "(x)|y");
        no("y", "(x)|y");
        yes("a*", "a*");
        no("aaa", "a*");
        yes("a?", "a?");
        no("a", "a?");
        yes("{2}", "{2}");
        yes("a\\Qb", "a\\Qb");
    }

    @Test
    void caseSensitiveFullMatch() {
        no("ABC", "abc");
        no("abcd", "abc");
        no("xabc", "abc");
        no("abc\n", "abc");
    }

    @Test
    void noCatastrophicBacktracking() {
        String many = "a".repeat(5000);
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(Bool3.FALSE, Like.matches(many, "%a".repeat(25) + "b"));
            assertEquals(Bool3.TRUE, Like.matches(many + "b", "%a".repeat(25) + "%b"));
            assertEquals(Bool3.FALSE, Like.matches(many, "_%".repeat(25) + "b"));
        });
    }

    @Test
    void metamorphicProperties() {
        Random rnd = new Random(11);
        String alphabet = "ab.*[";
        for (int i = 0; i < 300; i++) {
            StringBuilder sb = new StringBuilder();
            int n = rnd.nextInt(9);
            for (int j = 0; j < n; j++) {
                sb.append(alphabet.charAt(rnd.nextInt(alphabet.length())));
            }
            String s = sb.toString();
            yes(s, s);
            yes(s, "%");
            yes(s, "%" + s + "%");
            yes(s, "_".repeat(s.length()));
            no(s, "_".repeat(s.length() + 1));
            no(s, s + "x");
            if (!s.isEmpty()) {
                yes(s, "_" + s.substring(1));
                yes(s, s.substring(0, s.length() - 1) + "%");
            }
        }
    }
}
