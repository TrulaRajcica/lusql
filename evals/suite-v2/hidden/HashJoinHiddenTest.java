package com.algebra.lusql.evalhidden;

import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.executor.HashJoin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja E2 (suite-v2) — sub-agent ga nikad ne vidi. */
class HashJoinHiddenTest {

    private static Object[] row(Object... xs) {
        return xs;
    }

    /** Referentna semantika: ugniježđena petlja, par prolazi samo kad je l.k = r.k točno TRUE. */
    private static List<Object[]> nested(List<Object[]> left, int lk, List<Object[]> right, int rk) {
        List<Object[]> out = new ArrayList<>();
        for (Object[] l : left) {
            for (Object[] r : right) {
                if (Values.eq(l[lk], r[rk]).isTrue()) {
                    Object[] o = Arrays.copyOf(l, l.length + r.length);
                    System.arraycopy(r, 0, o, l.length, r.length);
                    out.add(o);
                }
            }
        }
        return out;
    }

    private static void assertRows(List<Object[]> expected, List<Object[]> actual) {
        assertEquals(expected.size(), actual.size(), "broj redova");
        for (int i = 0; i < expected.size(); i++) {
            assertArrayEquals(expected.get(i), actual.get(i), "red " + i);
        }
    }

    @Test
    void nullKeysNeverMatchEachOther() {
        List<Object[]> l = List.of(row(null, "l0"), row(1L, "l1"));
        List<Object[]> r = List.of(row(null, "r0"), row(1L, "r1"), row(null, "r2"));
        List<Object[]> out = HashJoin.join(l, 0, r, 0);
        assertRows(List.<Object[]>of(row(1L, "l1", 1L, "r1")), out);
    }

    @Test
    void duplicatesOnBothSidesGiveCrossProductInNestedLoopOrder() {
        List<Object[]> l = List.of(row("a", 1L), row("b", 2L), row("a", 3L));
        List<Object[]> r = List.of(row(10L, "a"), row(20L, "a"), row(30L, "c"), row(40L, "b"), row(50L, "a"));
        List<Object[]> out = HashJoin.join(l, 0, r, 1);
        assertRows(nested(l, 0, r, 1), out);
        assertEquals(7, out.size());
        assertArrayEquals(row("a", 1L, 10L, "a"), out.get(0));
        assertArrayEquals(row("a", 1L, 20L, "a"), out.get(1));
        assertArrayEquals(row("a", 1L, 50L, "a"), out.get(2));
        assertArrayEquals(row("b", 2L, 40L, "b"), out.get(3));
    }

    @Test
    void boxedKeysOutsideSmallCacheStillMatch() {
        Long a = Long.valueOf(123_456_789L);
        Long b = Long.valueOf(Long.parseLong("123456789"));
        List<Object[]> out = HashJoin.join(List.<Object[]>of(row(a)), 0, List.<Object[]>of(row(b)), 0);
        assertEquals(1, out.size());
        String s1 = new String("ključ");
        String s2 = new String("ključ");
        assertEquals(1, HashJoin.join(List.<Object[]>of(row(s1)), 0, List.<Object[]>of(row(s2)), 0).size());
    }

    @Test
    void outputRowsAreFreshAndInputsUntouched() {
        Object[] l0 = row(1L, "x");
        Object[] r0 = row("y", 1L);
        List<Object[]> left = new ArrayList<>(List.<Object[]>of(l0));
        List<Object[]> right = new ArrayList<>(List.<Object[]>of(r0));
        List<Object[]> out = HashJoin.join(left, 0, right, 1);
        assertArrayEquals(row(1L, "x", "y", 1L), out.get(0));
        out.get(0)[0] = 99L;
        assertEquals(1L, l0[0]);
        assertEquals(1, left.size());
        assertEquals(1, right.size());
        assertArrayEquals(row(1L, "x"), l0);
        assertArrayEquals(row("y", 1L), r0);
        assertTrue(HashJoin.join(List.of(), 0, right, 0).isEmpty());
        assertTrue(HashJoin.join(left, 0, List.of(), 0).isEmpty());
    }

    @Test
    void metamorphicEqualsNestedLoopOnRandomDataWithNullsAndDuplicates() {
        Random rnd = new Random(7);
        for (int iter = 0; iter < 200; iter++) {
            List<Object[]> l = new ArrayList<>();
            List<Object[]> r = new ArrayList<>();
            int nl = rnd.nextInt(15);
            int nr = rnd.nextInt(15);
            for (int i = 0; i < nl; i++) {
                l.add(row(rnd.nextInt(6) == 0 ? null : (long) rnd.nextInt(5), "l" + i));
            }
            for (int i = 0; i < nr; i++) {
                r.add(row("r" + i, rnd.nextInt(6) == 0 ? null : (long) rnd.nextInt(5)));
            }
            assertRows(nested(l, 0, r, 1), HashJoin.join(l, 0, r, 1));
        }
    }

    @Test
    void largeUniqueKeysRunInLinearTime() {
        int n = 50_000;
        List<Object[]> l = new ArrayList<>(n);
        List<Object[]> r = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            l.add(row((long) i, i));
            r.add(row((long) (n - 1 - i), i));
        }
        HashJoin.join(l.subList(0, 1000), 0, r.subList(0, 1000), 0);   // zagrijavanje
        long t0 = System.nanoTime();
        List<Object[]> out = HashJoin.join(l, 0, r, 0);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(n, out.size());
        assertTrue(ms < 1000, "50k x 50k s jedinstvenim ključevima trajao je " + ms + " ms (ugniježđena petlja?)");
    }
}
