package com.algebra.lusql.evalhidden;

import com.algebra.lusql.executor.Aggregates;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja E1 (suite-v2) — sub-agent ga nikad ne vidi. */
class AggregatesHiddenTest {

    private static List<Long> longs(Long... xs) {
        return new ArrayList<>(Arrays.asList(xs));
    }

    @Test
    void nullsAreSkippedExceptByCountStar() {
        List<Long> v = longs(1L, null, 2L, null);
        assertEquals(4, Aggregates.countStar(v));
        assertEquals(2, Aggregates.count(v));
        assertEquals(3L, Aggregates.sum(v));
        assertEquals(1.5, Aggregates.avg(v), 0.0);       // nazivnik je 2, ne 4
        assertEquals(1L, Aggregates.min(v));
        assertEquals(2L, Aggregates.max(v));
    }

    @Test
    void allNullOrEmptyGivesNullNotZero() {
        for (List<Long> v : List.of(longs(), longs((Long) null), longs(null, null, null))) {
            assertNull(Aggregates.sum(v), "SUM nad samim NULL-ovima je NULL");
            assertNull(Aggregates.avg(v), "AVG nad samim NULL-ovima je NULL");
            assertNull(Aggregates.min(v));
            assertNull(Aggregates.max(v));
            assertEquals(0, Aggregates.count(v));
            assertEquals(v.size(), Aggregates.countStar(v));
        }
    }

    @Test
    void sumOverflowThrowsInBothDirections() {
        assertThrows(ArithmeticException.class, () -> Aggregates.sum(longs(Long.MAX_VALUE, 1L)));
        assertThrows(ArithmeticException.class, () -> Aggregates.sum(longs(Long.MIN_VALUE, -1L)));
        assertThrows(ArithmeticException.class, () -> Aggregates.sum(longs(Long.MAX_VALUE, null, Long.MAX_VALUE)));
    }

    @Test
    void sumIsExactWhenFinalResultFitsEvenIfPrefixOverflows() {
        assertEquals(Long.MAX_VALUE, Aggregates.sum(longs(Long.MAX_VALUE, 1L, -1L)));
        assertEquals(Long.MIN_VALUE, Aggregates.sum(longs(Long.MIN_VALUE, -5L, 5L)));
        assertEquals(-1L, Aggregates.sum(longs(Long.MAX_VALUE, Long.MIN_VALUE)));
    }

    @Test
    void avgIsRealDivisionAndDoesNotOverflow() {
        assertEquals(1.5, Aggregates.avg(longs(1L, 2L)), 0.0);
        assertEquals(-1.5, Aggregates.avg(longs(-1L, -2L)), 0.0);
        assertEquals(0.5, Aggregates.avg(longs(0L, 1L)), 0.0);
        assertEquals(9.223372036854775807E18, Aggregates.avg(longs(Long.MAX_VALUE, Long.MAX_VALUE)), 1e3);
        assertEquals(-9.223372036854775808E18, Aggregates.avg(longs(Long.MIN_VALUE, Long.MIN_VALUE)), 1e3);
        assertEquals(Long.MAX_VALUE / 2.0, Aggregates.avg(longs(Long.MAX_VALUE, 0L)), 1e3);
    }

    @Test
    void minMaxUseValueOrderNotIdentity() {
        assertEquals("B", Aggregates.min(List.of("a", "B", "b")));      // velika slova prije malih
        assertEquals("b", Aggregates.max(List.of("a", "B", "b")));
        assertEquals(false, Aggregates.min(Arrays.asList(true, null, false)));
        assertEquals(true, Aggregates.max(Arrays.asList(true, null, false)));
        List<Long> big = longs(Long.valueOf(100_000L), Long.valueOf(-100_000L), null);
        assertEquals(-100_000L, Aggregates.min(big));
        assertEquals(100_000L, Aggregates.max(big));
    }

    @Test
    void inputIsNotModified() {
        List<Long> v = longs(3L, null, 1L, 2L);
        List<Long> copy = new ArrayList<>(v);
        Aggregates.sum(v);
        Aggregates.avg(v);
        Aggregates.min(v);
        Aggregates.max(v);
        Aggregates.count(v);
        assertEquals(copy, v);
    }

    @Test
    void metamorphicPermutationAndNullPaddingInvariance() {
        Random rnd = new Random(42);
        for (int iter = 0; iter < 300; iter++) {
            List<Long> v = new ArrayList<>();
            int n = rnd.nextInt(12);
            for (int i = 0; i < n; i++) {
                v.add(rnd.nextInt(5) == 0 ? null : (long) (rnd.nextInt(2001) - 1000));
            }
            List<Long> shuffled = new ArrayList<>(v);
            Collections.shuffle(shuffled, rnd);
            List<Long> padded = new ArrayList<>(v);
            padded.add(null);
            padded.add(0, null);
            for (List<Long> w : List.of(shuffled, padded)) {
                assertEquals(Aggregates.sum(v), Aggregates.sum(w));
                assertEquals(Aggregates.avg(v), Aggregates.avg(w));
                assertEquals(Aggregates.min(v), Aggregates.min(w));
                assertEquals(Aggregates.max(v), Aggregates.max(w));
                assertEquals(Aggregates.count(v), Aggregates.count(w));
            }
            assertEquals(Aggregates.countStar(v) + 2, Aggregates.countStar(padded));
            Long s = Aggregates.sum(v);
            if (s != null) {
                assertEquals((double) s / Aggregates.count(v), Aggregates.avg(v), 1e-9);
            }
        }
    }
}
