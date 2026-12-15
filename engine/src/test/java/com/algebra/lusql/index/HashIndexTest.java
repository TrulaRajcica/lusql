package com.algebra.lusql.index;

import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.storage.RID;
import java.util.List;
import org.junit.jupiter.api.Test;

class HashIndexTest {

    private static RID r(int s) {
        return new RID(s);
    }

    private static HashIndex sample() {
        HashIndex ix = new HashIndex();
        ix.insert(30L, r(0));
        ix.insert(30L, r(3));
        ix.insert(40L, r(2));
        return ix;
    }

    @Test
    void duplicatesAndOrder() {
        HashIndex ix = sample();
        assertEquals(List.of(r(0), r(3)), ix.lookup(30L));
        assertEquals(List.of(r(2)), ix.lookup(40L));
        assertEquals(List.of(), ix.lookup(99L));
        assertEquals(3, ix.size());
        ix.insert(50L, r(5));
        ix.insert(50L, r(1));
        assertEquals(List.of(r(1), r(5)), ix.lookup(50L));
    }

    @Test
    void distinctInstances() {
        HashIndex ix = new HashIndex();
        Long k1 = Long.valueOf(Long.parseLong("1000"));
        Long k2 = Long.valueOf(Long.parseLong("1000"));
        assertNotSame(k1, k2);
        ix.insert(k1, r(1));
        assertEquals(List.of(r(1)), ix.lookup(k2));
        String s1 = new String("Ada");
        ix.insert(s1, r(2));
        assertNotSame(s1, "Ada");
        assertEquals(List.of(r(2)), ix.lookup("Ada"));
        ix.insert(Boolean.TRUE, r(3));
        assertEquals(List.of(r(3)), ix.lookup(Boolean.TRUE));
    }

    @Test
    void deleteAndErrors() {
        HashIndex ix = sample();
        ix.delete(30L, r(0));
        assertEquals(List.of(r(3)), ix.lookup(30L));
        ix.delete(30L, r(3));
        assertEquals(List.of(), ix.lookup(30L));
        assertEquals(1, ix.size());
        IllegalStateException e1 = assertThrows(IllegalStateException.class, () -> ix.delete(30L, r(0)));
        assertEquals("missing index entry: 30 -> 0", e1.getMessage());
        IllegalStateException e2 = assertThrows(IllegalStateException.class, () -> ix.insert(40L, r(2)));
        assertEquals("duplicate index entry: 40 -> 2", e2.getMessage());
        assertEquals(1, ix.size());
        assertEquals(List.of(r(2)), ix.lookup(40L));
        assertEquals(List.of(), ix.lookup(30L));
    }

    @Test
    void reinsertAfterDelete() {
        HashIndex ix = sample();
        ix.delete(40L, r(2));
        ix.insert(40L, r(7));
        assertEquals(List.of(r(7)), ix.lookup(40L));
    }

    @Test
    void nulls() {
        HashIndex ix = new HashIndex();
        ix.insert(null, r(9));
        assertEquals(0, ix.size());
        assertEquals(List.of(), ix.lookup(null));
        assertDoesNotThrow(() -> ix.delete(null, r(9)));
        assertThrows(NullPointerException.class, () -> ix.insert(null, null));
        assertThrows(NullPointerException.class, () -> ix.insert(1L, null));
    }

    @Test
    void unsupportedTypes() {
        HashIndex ix = new HashIndex();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ix.insert(Integer.valueOf(1), r(1)));
        assertTrue(e.getMessage().startsWith("unsupported index key type: "));
        assertThrows(IllegalArgumentException.class, () -> ix.lookup(Integer.valueOf(1)));
        assertThrows(IllegalArgumentException.class, () -> ix.lookup(1.0));
        assertThrows(IllegalArgumentException.class, () -> ix.delete(1.0, r(1)));
    }

    @Test
    void returnedListImmutableCopy() {
        HashIndex ix = sample();
        List<RID> l = ix.lookup(30L);
        assertThrows(UnsupportedOperationException.class, () -> l.add(r(8)));
        ix.insert(30L, r(8));
        assertEquals(List.of(r(0), r(3)), l);
        assertEquals(List.of(r(0), r(3), r(8)), ix.lookup(30L));
    }

    @Test
    void kindAndRange() {
        HashIndex ix = new HashIndex();
        assertEquals(IndexKind.HASH, ix.kind());
        assertFalse(ix.supportsRange());
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class,
                () -> ix.range(1L, true, 5L, true));
        assertEquals("hash index has no range", e.getMessage());
        assertArrayEquals(new IndexKind[] {IndexKind.HASH, IndexKind.BTREE}, IndexKind.values());
    }

    @Test
    void interfaceCheck() {
        assertTrue(Index.class.isInterface());
        assertTrue(((Object) new HashIndex()) instanceof Index);
    }
}
