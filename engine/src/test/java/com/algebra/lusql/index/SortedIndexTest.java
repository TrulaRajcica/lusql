package com.algebra.lusql.index;

import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SortedIndexTest {

    private static RID r(int s) {
        return new RID(s);
    }

    private static List<RID> rs(int... slots) {
        List<RID> l = new ArrayList<>();
        for (int s : slots) {
            l.add(r(s));
        }
        return l;
    }

    private static SortedIndex ages() {
        SortedIndex ix = new SortedIndex();
        ix.insert(30L, r(0));
        ix.insert(null, r(1));
        ix.insert(40L, r(2));
        ix.insert(30L, r(3));
        ix.insert(22L, r(4));
        return ix;
    }

    @Test
    void lookupAndSize() {
        SortedIndex ix = ages();
        assertEquals(rs(0, 3), ix.lookup(30L));
        assertEquals(4, ix.size());
    }

    @Test
    void ranges() {
        SortedIndex ix = ages();
        assertEquals(rs(0, 3, 2), ix.range(30L, true, null, true));
        assertEquals(rs(2), ix.range(30L, false, null, true));
        assertEquals(rs(4), ix.range(null, true, 30L, false));
        assertEquals(rs(4, 0, 3), ix.range(null, true, 30L, true));
        assertEquals(rs(4, 0, 3, 2), ix.range(20L, true, 40L, true));
        assertEquals(rs(0, 3), ix.range(22L, false, 40L, false));
        assertEquals(rs(4, 0, 3, 2), ix.range(null, true, null, true));
    }

    @Test
    void emptyIntervals() {
        SortedIndex ix = ages();
        assertEquals(List.of(), ix.range(40L, true, 20L, true));
        assertEquals(List.of(), ix.range(30L, true, 30L, false));
        assertEquals(List.of(), ix.range(30L, false, 30L, true));
        assertEquals(List.of(), ix.range(41L, true, null, true));
        assertEquals(rs(0, 3), ix.range(30L, true, 30L, true));
    }

    @Test
    void extremesAndEqualInstances() {
        SortedIndex ix = new SortedIndex();
        ix.insert(Long.MIN_VALUE, r(0));
        ix.insert(Long.MAX_VALUE, r(1));
        ix.insert(Long.valueOf(Long.parseLong("1000")), r(2));
        assertEquals(rs(0, 2, 1), ix.range(Long.MIN_VALUE, true, Long.MAX_VALUE, true));
        assertEquals(rs(2, 1), ix.range(Long.MIN_VALUE, false, null, true));
        assertEquals(rs(0, 2), ix.range(null, true, Long.MAX_VALUE, false));
        assertEquals(rs(2), ix.lookup(Long.valueOf(Long.parseLong("1000"))));
    }

    @Test
    void textAndBoolean() {
        SortedIndex t = new SortedIndex();
        t.insert("Ada", r(0));
        t.insert("Ben", r(1));
        t.insert("Cy", r(2));
        t.insert("b", r(3));
        assertEquals(rs(1), t.range("B", true, "C", false));
        SortedIndex b = new SortedIndex();
        b.insert(true, r(0));
        b.insert(false, r(1));
        b.insert(true, r(2));
        assertEquals(rs(0, 2), b.range(false, false, null, true));
    }

    @Test
    void deletes() {
        SortedIndex ix = ages();
        ix.delete(30L, r(0));
        assertEquals(rs(3, 2), ix.range(30L, true, null, true));
        ix.delete(30L, r(3));
        assertEquals(List.of(), ix.lookup(30L));
        assertEquals(rs(4, 2), ix.range(null, true, null, true));
        IllegalStateException e1 = assertThrows(IllegalStateException.class,
                () -> ix.delete(30L, r(3)));
        assertEquals("missing index entry: 30 -> 3", e1.getMessage());
        IllegalStateException e2 = assertThrows(IllegalStateException.class,
                () -> ix.insert(40L, r(2)));
        assertEquals("duplicate index entry: 40 -> 2", e2.getMessage());
        assertEquals(2, ix.size());
    }

    @Test
    void badTypeAndImmutability() {
        SortedIndex ix = ages();
        assertThrows(IllegalArgumentException.class, () -> ix.range(1, true, null, true));
        assertThrows(IllegalArgumentException.class, () -> ix.range(null, true, 1, true));
        assertThrows(IllegalArgumentException.class, () -> ix.insert(1, r(9)));
        assertThrows(IllegalArgumentException.class, () -> ix.lookup(1));
        assertThrows(UnsupportedOperationException.class, () -> ix.lookup(30L).add(r(9)));
        assertThrows(UnsupportedOperationException.class,
                () -> ix.range(null, true, null, true).add(r(9)));
        assertThrows(UnsupportedOperationException.class,
                () -> ix.range(40L, true, 20L, true).add(r(9)));
    }

    @Test
    void sameAsHashIndex() {
        SortedIndex s = new SortedIndex();
        HashIndex h = new HashIndex();
        Random rnd = new Random(7);
        List<Object[]> live = new ArrayList<>();
        int next = 0;
        for (int i = 0; i < 1000; i++) {
            if (!live.isEmpty() && rnd.nextInt(3) == 0) {
                Object[] p = live.remove(rnd.nextInt(live.size()));
                s.delete(p[0], (RID) p[1]);
                h.delete(p[0], (RID) p[1]);
            } else {
                Long key = rnd.nextInt(10) == 0 ? null : Long.valueOf(rnd.nextInt(31));
                RID rid = r(next++);
                s.insert(key, rid);
                h.insert(key, rid);
                if (key != null) {
                    live.add(new Object[] {key, rid});
                }
            }
        }
        for (long k = 0; k <= 30; k++) {
            assertEquals(h.lookup(k), s.lookup(k));
        }
        assertEquals(h.size(), s.size());
    }

    @Test
    void kinds() {
        assertEquals(IndexKind.BTREE, new SortedIndex().kind());
        assertTrue(new SortedIndex().supportsRange());
        assertNotEquals(SortedIndex.class, HashIndex.class);
        assertNotEquals(new SortedIndex().kind(), new HashIndex().kind());
    }
}
