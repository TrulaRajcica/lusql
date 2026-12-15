package com.algebra.lusql.evalhidden;

import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.index.RangeIndex;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja E3 (suite-v2) — sub-agent ga nikad ne vidi. */
class RangeIndexHiddenTest {

    private static RID rid(int s) {
        return new RID(s);
    }

    private static List<RID> rids(int... s) {
        List<RID> out = new ArrayList<>();
        for (int x : s) {
            out.add(rid(x));
        }
        return out;
    }

    @Test
    void removeDeletesOnlyThatPair() {
        RangeIndex ix = new RangeIndex();
        ix.insert(5L, rid(1));
        ix.insert(5L, rid(2));
        ix.insert(5L, rid(3));
        assertTrue(ix.remove(5L, rid(2)));
        assertEquals(rids(1, 3), ix.lookup(5L));
        assertFalse(ix.remove(5L, rid(2)));
        assertFalse(ix.remove(6L, rid(1)));
        assertEquals(2, ix.size());
    }

    @Test
    void insertIsIdempotentAndOrderIsKeyThenSlot() {
        RangeIndex ix = new RangeIndex();
        ix.insert("b", rid(9));
        ix.insert("a", rid(4));
        ix.insert("b", rid(2));
        ix.insert("b", rid(9));
        ix.insert("a", rid(1));
        assertEquals(4, ix.size());
        assertEquals(rids(2, 9), ix.lookup("b"));
        assertEquals(rids(1, 4, 2, 9), ix.range(null, false, null, false));
    }

    @Test
    void nullKeysAreStoredButNeverMatch() {
        RangeIndex ix = new RangeIndex();
        ix.insert(null, rid(7));
        ix.insert(1L, rid(1));
        ix.insert(null, rid(8));
        assertEquals(3, ix.size());
        assertEquals(List.of(), ix.lookup(null));
        assertEquals(rids(1), ix.range(null, true, null, true));
        assertEquals(rids(1), ix.range(Long.MIN_VALUE, true, Long.MAX_VALUE, true));
        assertTrue(ix.remove(null, rid(7)));
        assertFalse(ix.remove(null, rid(7)));
        assertEquals(2, ix.size());
    }

    @Test
    void boundsAndInclusivity() {
        RangeIndex ix = new RangeIndex();
        for (int k = 1; k <= 5; k++) {
            ix.insert((long) k, rid(k * 10));
        }
        assertEquals(rids(20, 30, 40), ix.range(2L, true, 4L, true));
        assertEquals(rids(30), ix.range(2L, false, 4L, false));
        assertEquals(rids(30, 40), ix.range(2L, false, 4L, true));
        assertEquals(rids(40, 50), ix.range(4L, true, null, false));
        assertEquals(rids(10), ix.range(null, false, 2L, false));
        assertEquals(rids(30), ix.range(3L, true, 3L, true));
        assertEquals(List.of(), ix.range(3L, true, 3L, false));
        assertEquals(List.of(), ix.range(3L, false, 3L, false));
        assertEquals(List.of(), ix.range(4L, true, 2L, true), "lo > hi daje prazno, ne iznimku");
        assertEquals(List.of(), ix.range(9L, true, null, true));
    }

    @Test
    void returnedListsAreCopies() {
        RangeIndex ix = new RangeIndex();
        ix.insert(1L, rid(1));
        List<RID> a = ix.lookup(1L);
        a.add(rid(99));
        List<RID> b = ix.range(null, true, null, true);
        b.clear();
        assertEquals(rids(1), ix.lookup(1L));
        assertEquals(rids(1), ix.range(null, true, null, true));
        assertEquals(1, ix.size());
    }

    @Test
    void boxedKeysOutsideSmallCache() {
        RangeIndex ix = new RangeIndex();
        ix.insert(Long.valueOf(1_000_000L), rid(1));
        assertEquals(rids(1), ix.lookup(Long.valueOf(Long.parseLong("1000000"))));
        assertTrue(ix.remove(Long.valueOf(Long.parseLong("1000000")), rid(1)));
        assertEquals(0, ix.size());
    }

    private record Pair(Long key, int slot) {
    }

    @Test
    void metamorphicMatchesBruteForceUnderRandomOperations() {
        Random rnd = new Random(2026);
        RangeIndex ix = new RangeIndex();
        List<Pair> model = new ArrayList<>();
        for (int op = 0; op < 4000; op++) {
            Long key = rnd.nextInt(8) == 0 ? null : (long) (rnd.nextInt(41) - 20);
            int slot = rnd.nextInt(30);
            Pair p = new Pair(key, slot);
            if (rnd.nextInt(3) == 0) {
                boolean existed = model.remove(p);
                assertEquals(existed, ix.remove(key, rid(slot)), "remove " + p);
            } else {
                if (!model.contains(p)) {
                    model.add(p);
                }
                ix.insert(key, rid(slot));
            }
            assertEquals(model.size(), ix.size());
            if (op % 20 == 0) {
                Long lo = rnd.nextBoolean() ? null : (long) (rnd.nextInt(41) - 20);
                Long hi = rnd.nextBoolean() ? null : (long) (rnd.nextInt(41) - 20);
                boolean li = rnd.nextBoolean();
                boolean hiInc = rnd.nextBoolean();
                assertEquals(brute(model, lo, li, hi, hiInc), ix.range(lo, li, hi, hiInc),
                        "range(" + lo + "," + li + "," + hi + "," + hiInc + ")");
                Long k = (long) (rnd.nextInt(41) - 20);
                assertEquals(brute(model, k, true, k, true), ix.lookup(k), "lookup " + k);
            }
        }
    }

    private static List<RID> brute(List<Pair> model, Long lo, boolean li, Long hi, boolean hiInc) {
        TreeSet<Pair> sorted = new TreeSet<>(Comparator.comparing(Pair::key, Values::compare)
                .thenComparingInt(Pair::slot));
        for (Pair p : model) {
            if (p.key() == null) {
                continue;
            }
            boolean okLo = lo == null || (li ? Values.ge(p.key(), lo) : Values.gt(p.key(), lo)).isTrue();
            boolean okHi = hi == null || (hiInc ? Values.le(p.key(), hi) : Values.lt(p.key(), hi)).isTrue();
            if (okLo && okHi) {
                sorted.add(p);
            }
        }
        List<RID> out = new ArrayList<>();
        for (Pair p : sorted) {
            out.add(rid(p.slot()));
        }
        return out;
    }

    @Test
    void rangeQueriesAreLogarithmicNotLinear() {
        RangeIndex ix = new RangeIndex();
        int n = 200_000;
        for (int i = 0; i < n; i++) {
            ix.insert((long) i, rid(i));
        }
        for (int i = 0; i < 2000; i++) {                       // zagrijavanje
            ix.range((long) i, true, (long) i + 5, true);
        }
        long t0 = System.nanoTime();
        int total = 0;
        for (int q = 0; q < 20_000; q++) {
            long lo = (q * 7919L) % (n - 10);
            total += ix.range(lo, true, lo + 9, true).size();
            total += ix.lookup(lo).size();
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(20_000 * 11, total);
        assertTrue(ms < 1500, "20k upita nad 200k ključeva trajalo je " + ms + " ms (linearni prolaz?)");
    }
}
