package com.algebra.lusql.evalhidden;

import com.algebra.lusql.executor.RowOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja A2 — sub-agent ga nikad ne vidi. */
class RowOrderHiddenTest {

    private static Object[] r(Object... v) {
        return v;
    }

    private static List<Object> col(List<Object[]> rows, int i) {
        List<Object> out = new ArrayList<>();
        for (Object[] row : rows) {
            out.add(row[i]);
        }
        return out;
    }

    @Test
    void nullIsLargest() {
        List<Object[]> rows = List.of(r(2L), r((Object) null), r(1L), r((Object) null), r(-5L));
        RowOrder asc = new RowOrder(new int[] {0}, new boolean[] {false});
        RowOrder desc = new RowOrder(new int[] {0}, new boolean[] {true});
        assertEquals(Arrays.asList(-5L, 1L, 2L, null, null), col(RowOrder.sorted(rows, asc), 0));
        assertEquals(Arrays.asList(null, null, 2L, 1L, -5L), col(RowOrder.sorted(rows, desc), 0));
    }

    @Test
    void equalBoxedValuesFallThroughToNextKey() {
        RowOrder o = new RowOrder(new int[] {0, 1}, new boolean[] {false, false});
        Object[] a = r(Long.valueOf(Long.parseLong("1000")), "b");
        Object[] b = r(Long.valueOf(Long.parseLong("1000")), "a");
        assertNotSame(a[0], b[0]);
        assertEquals(1, o.compare(a, b));
        assertEquals(-1, o.compare(b, a));
        assertEquals(0, o.compare(a, r(Long.valueOf(Long.parseLong("1000")), "b")));
    }

    @Test
    void extremeValuesDoNotOverflow() {
        RowOrder o = new RowOrder(new int[] {0}, new boolean[] {false});
        assertEquals(-1, o.compare(r(Long.MIN_VALUE), r(Long.MAX_VALUE)));
        assertEquals(1, o.compare(r(Long.MAX_VALUE), r(-1L)));
        assertEquals(1, o.compare(r((Object) null), r(Long.MAX_VALUE)));
    }

    @Test
    void mixedDirectionsAndTypes() {
        RowOrder o = new RowOrder(new int[] {1, 0}, new boolean[] {true, false});
        List<Object[]> rows = List.of(r(3L, "x"), r(1L, "y"), r(2L, "x"), r(0L, null), r(5L, "y"));
        List<Object[]> s = RowOrder.sorted(rows, o);
        assertEquals(Arrays.asList(0L, 1L, 5L, 2L, 3L), col(s, 0));
        RowOrder bools = new RowOrder(new int[] {0}, new boolean[] {false});
        assertEquals(-1, bools.compare(r(false), r(true)));
    }

    @Test
    void sortIsStableAndInputUntouched() {
        Object[] a = r(1L, "first");
        Object[] b = r(0L, "x");
        Object[] c = r(1L, "second");
        Object[] d = r(1L, "third");
        List<Object[]> input = new ArrayList<>(List.of(a, b, c, d));
        List<Object[]> copy = new ArrayList<>(input);
        List<Object[]> s = RowOrder.sorted(input, new RowOrder(new int[] {0}, new boolean[] {false}));
        assertEquals(List.of(b, a, c, d), s);
        assertEquals(copy, input);
        s.clear();
        assertEquals(4, input.size());
    }

    @Test
    void constructorValidatesAndCopies() {
        assertThrows(IllegalArgumentException.class, () -> new RowOrder(new int[] {0, 1}, new boolean[] {false}));
        assertThrows(IllegalArgumentException.class, () -> new RowOrder(new int[] {}, new boolean[] {}));
        assertThrows(NullPointerException.class, () -> new RowOrder(null, new boolean[] {false}));
        int[] cols = {0};
        boolean[] desc = {false};
        RowOrder o = new RowOrder(cols, desc);
        cols[0] = 1;
        desc[0] = true;
        assertEquals(-1, o.compare(r(1L, 0L), r(2L, 9L)));
    }

    @Test
    void antisymmetryAndReflexivityOnRandomRows() {
        Random rnd = new Random(7);
        RowOrder o = new RowOrder(new int[] {0, 1}, new boolean[] {rnd.nextBoolean(), true});
        for (int i = 0; i < 400; i++) {
            Object[] x = randomRow(rnd);
            Object[] y = randomRow(rnd);
            int xy = o.compare(x, y);
            int yx = o.compare(y, x);
            assertTrue(xy == -1 || xy == 0 || xy == 1);
            assertEquals(-xy, yx, Arrays.toString(x) + " vs " + Arrays.toString(y));
            assertEquals(0, o.compare(x, x.clone()));
        }
    }

    private static Object[] randomRow(Random rnd) {
        Object n = rnd.nextInt(5) == 0 ? null : Long.valueOf(rnd.nextInt(7) - 3 + (rnd.nextBoolean() ? 1000L : 0L));
        Object s = rnd.nextInt(5) == 0 ? null : String.valueOf((char) ('a' + rnd.nextInt(3)));
        return r(n, s);
    }
}
