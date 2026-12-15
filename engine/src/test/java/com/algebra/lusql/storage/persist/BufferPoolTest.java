package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BufferPoolTest {

    @TempDir
    Path dir;

    private final List<PageFile> opened = new ArrayList<>();

    @AfterEach
    void closeFiles() {
        for (PageFile f : opened) {
            f.close();
        }
    }

    /** PageFile s 10 stranica; stranica i ima putInt(0, base + i). */
    private PageFile tenPages(String name, int base) {
        PageFile f = PageFile.open(dir.resolve(name));
        opened.add(f);
        for (int i = 0; i < 10; i++) {
            byte[] buf = new byte[PageFile.PAGE_SIZE];
            Page p = new Page(f, i, buf);
            p.putInt(0, base + i);
            f.write(i, buf);
        }
        return f;
    }

    private PageFile tenPages() {
        return tenPages("data.pg", 0);
    }

    private static List<Integer> ids(BufferPool pool) {
        return pool.residentKeys().stream().map(PageKey::pageId).collect(Collectors.toList());
    }

    private static void touch(BufferPool pool, PageFile f, int id) {
        Page p = pool.fetch(f, id);
        pool.unpin(p, false);
    }

    // (1)
    @Test
    void zeroCapacityRejected() {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> new BufferPool(0));
        assertEquals("buffer pool capacity must be >= 1", e.getMessage());
    }

    // (2)
    @Test
    void lruOrderAndEviction() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(3);
        for (int i = 0; i < 3; i++) {
            Page p = pool.fetch(f, i);
            assertEquals(i, p.getInt(0));
            pool.unpin(p, false);
        }
        assertEquals(3, pool.misses());
        assertEquals(List.of(0, 1, 2), ids(pool));

        touch(pool, f, 0);
        assertEquals(1, pool.hits());
        assertEquals(List.of(1, 2, 0), ids(pool));

        Page p3 = pool.fetch(f, 3);
        assertEquals(3, p3.getInt(0));
        pool.unpin(p3, false);
        assertEquals(List.of(2, 0, 3), ids(pool));
        assertEquals(1, pool.evictions());

        Page p1 = pool.fetch(f, 1);
        assertEquals(1, p1.getInt(0));
        pool.unpin(p1, false);
        assertEquals(List.of(0, 3, 1), ids(pool));
        assertFalse(pool.isResident(f, 2));
        assertEquals(2, pool.evictions());
        assertEquals(1, pool.hits());
        assertEquals(5, pool.misses());
    }

    // (3)
    @Test
    void residentCountIsBounded() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(4);
        Random rnd = new Random(7);
        for (int n = 0; n < 1000; n++) {
            int id = rnd.nextInt(10);
            Page p = pool.fetch(f, id);
            assertTrue(pool.residentCount() <= 4);
            assertEquals(id, p.getInt(0));
            pool.unpin(p, false);
            assertTrue(pool.residentCount() <= 4);
        }
        assertEquals(4, pool.maxResidentCount());
        assertEquals(1000, pool.hits() + pool.misses());
        assertEquals(pool.misses() - 4, pool.evictions());
        assertEquals(pool.misses(), f.reads());
    }

    // (4)
    @Test
    void sequentialScanLargerThanPoolHasNoHits() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(4);
        for (int i = 0; i < 10; i++) {
            touch(pool, f, i);
        }
        long hitsAfterFirst = pool.hits();
        for (int i = 0; i < 10; i++) {
            touch(pool, f, i);
        }
        assertEquals(0, pool.hits() - hitsAfterFirst);
        assertEquals(0, pool.hits());
        assertEquals(20, pool.misses());
        assertEquals(16, pool.evictions());
    }

    // (5)
    @Test
    void pinnedPageIsNotEvicted() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        Page p0 = pool.fetch(f, 0); // ostaje prikvačena
        touch(pool, f, 1);
        Page p2 = pool.fetch(f, 2);
        assertEquals(Set.of(0, 2), Set.copyOf(ids(pool)));
        assertTrue(pool.isResident(f, 0));
        assertFalse(pool.isResident(f, 1));
        assertEquals(1, pool.evictions());
        pool.unpin(p0, false);
        pool.unpin(p2, false);
    }

    @Test
    void exhaustedPoolThrowsWithoutStateChange() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        pool.fetch(f, 0);
        pool.fetch(f, 1);
        List<PageKey> keys = pool.residentKeys();
        long h = pool.hits();
        long m = pool.misses();
        long ev = pool.evictions();
        long reads = f.reads();
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> pool.fetch(f, 2));
        assertEquals("buffer pool exhausted: all 2 pages pinned", e.getMessage());
        assertEquals(keys, pool.residentKeys());
        assertEquals(h, pool.hits());
        assertEquals(m, pool.misses());
        assertEquals(ev, pool.evictions());
        assertEquals(reads, f.reads());
        assertEquals(2, pool.residentCount());
    }

    @Test
    void doubleFetchPinsTwiceAndReturnsSameObject() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        Page a = pool.fetch(f, 5);
        Page b = pool.fetch(f, 5);
        assertSame(a, b);
        assertEquals(2, pool.pinCount(f, 5));
        pool.unpin(a, false);
        assertEquals(1, pool.pinCount(f, 5));
        pool.unpin(b, false);
        assertEquals(0, pool.pinCount(f, 5));
        assertEquals(0, pool.pinCount(f, 6));
    }

    @Test
    void unpinMoreThanFetchedThrows() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        Page p = pool.fetch(f, 1);
        pool.unpin(p, false);
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> pool.unpin(p, false));
        assertTrue(e.getMessage().startsWith("page not pinned: "), e.getMessage());
    }

    @Test
    void unpinForeignPageObjectThrows() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        Page pooled = pool.fetch(f, 1);
        Page foreign = new Page(f, 1, new byte[PageFile.PAGE_SIZE]);
        assertNotSame(pooled, foreign);
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> pool.unpin(foreign, false));
        assertTrue(e.getMessage().startsWith("page not pinned: "), e.getMessage());
        assertEquals(1, pool.pinCount(f, 1));
        Page notResident = new Page(f, 7, new byte[PageFile.PAGE_SIZE]);
        assertThrows(IllegalStateException.class, () -> pool.unpin(notResident, false));
    }

    // (6)
    @Test
    void dirtyUnpinWritesThrough() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        Page p = pool.fetch(f, 3);
        p.putInt(0, 999);
        long writesBefore = f.writes();
        pool.unpin(p, true);
        assertEquals(writesBefore + 1, f.writes());
        assertTrue(pool.isResident(f, 3));

        try (PageFile other = PageFile.open(f.path())) {
            byte[] buf = new byte[PageFile.PAGE_SIZE];
            other.read(3, buf);
            assertEquals(999, new Page(other, 3, buf).getInt(0));
        }

        long writesAfter = f.writes();
        touch(pool, f, 4);
        touch(pool, f, 5); // izbacuje 3
        assertFalse(pool.isResident(f, 3));
        assertEquals(writesAfter, f.writes());

        Page again = pool.fetch(f, 3);
        assertEquals(999, again.getInt(0));
        again.putInt(0, 1234);
        pool.unpin(again, false);
        assertEquals(writesAfter, f.writes());
    }

    // (7)
    @Test
    void allocateAddsZeroPinnedResidentPage() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(3);
        int before = f.pageCount();
        Page p = pool.allocate(f);
        assertEquals(before + 1, f.pageCount());
        assertEquals(before, p.pageId());
        for (byte b : p.data()) {
            assertEquals(0, b);
        }
        assertTrue(pool.isResident(f, p.pageId()));
        assertEquals(1, pool.pinCount(f, p.pageId()));
        assertEquals(1, pool.misses());
        assertEquals(0, pool.hits());
        pool.unpin(p, false);
    }

    // (8)
    @Test
    void twoFilesShareThePool() {
        PageFile a = tenPages("a.pg", 0);
        PageFile b = tenPages("b.pg", 100);
        BufferPool pool = new BufferPool(4);
        Page a0 = pool.fetch(a, 0);
        Page b0 = pool.fetch(b, 0);
        assertNotSame(a0, b0);
        assertEquals(0, a0.getInt(0));
        assertEquals(100, b0.getInt(0));
        assertEquals(2, pool.misses());
        pool.unpin(a0, false);
        pool.unpin(b0, false);
        touch(pool, a, 1);
        touch(pool, b, 1);

        pool.discard(a);
        assertFalse(pool.isResident(a, 0));
        assertFalse(pool.isResident(a, 1));
        assertTrue(pool.isResident(b, 0));
        assertTrue(pool.isResident(b, 1));
        assertEquals(2, pool.residentCount());
        assertEquals(0, pool.evictions());
    }

    @Test
    void discardWithPinnedPageThrowsWithoutChange() {
        PageFile a = tenPages("a.pg", 0);
        PageFile b = tenPages("b.pg", 100);
        BufferPool pool = new BufferPool(4);
        touch(pool, a, 0);
        Page pinned = pool.fetch(a, 1);
        touch(pool, b, 0);
        List<PageKey> keys = pool.residentKeys();
        IllegalStateException e =
                assertThrows(IllegalStateException.class, () -> pool.discard(a));
        assertTrue(e.getMessage().startsWith("cannot discard pinned page: "), e.getMessage());
        assertEquals(keys, pool.residentKeys());
        assertEquals(1, pool.pinCount(a, 1));
        pool.unpin(pinned, false);
    }

    // (9)
    @Test
    void observersDoNotChangeLruOrder() {
        PageFile f = tenPages();
        BufferPool plain = new BufferPool(3);
        BufferPool observed = new BufferPool(3);
        int[] seq = {0, 1, 2, 0, 3, 1, 4, 2, 0, 5};
        for (int id : seq) {
            touch(plain, f, id);
            // promatranje najdavnije korištene stranice ne smije je "osvježiti"
            List<PageKey> keys = observed.residentKeys();
            if (!keys.isEmpty()) {
                PageKey lru = keys.get(0);
                observed.pinCount(lru.file(), lru.pageId());
                observed.isResident(lru.file(), lru.pageId());
            }
            for (int k = 0; k < 10; k++) {
                observed.pinCount(f, k);
                observed.isResident(f, k);
            }
            touch(observed, f, id);
            assertEquals(ids(plain), ids(observed));
        }
        assertEquals(plain.evictions(), observed.evictions());
        assertEquals(plain.hits(), observed.hits());
    }

    @Test
    void residentKeysIsImmutable() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(2);
        touch(pool, f, 0);
        List<PageKey> keys = pool.residentKeys();
        assertThrows(UnsupportedOperationException.class, keys::clear);
        assertEquals(new PageKey(f, 0), keys.get(0));
    }

    @Test
    void resetStatsClearsCounters() {
        PageFile f = tenPages();
        BufferPool pool = new BufferPool(3);
        for (int i = 0; i < 5; i++) {
            touch(pool, f, i);
        }
        touch(pool, f, 4);
        pool.discard(f);
        touch(pool, f, 0);
        touch(pool, f, 1);
        assertEquals(3, pool.maxResidentCount());
        pool.resetStats();
        assertEquals(0, pool.hits());
        assertEquals(0, pool.misses());
        assertEquals(0, pool.evictions());
        assertEquals(2, pool.maxResidentCount());
        assertEquals(2, pool.residentCount());
    }

    @Test
    void pageKeyValidation() {
        PageFile f = tenPages();
        assertThrows(NullPointerException.class, () -> new PageKey(null, 0));
        assertThrows(IllegalArgumentException.class, () -> new PageKey(f, -1));
        BufferPool pool = new BufferPool(2);
        assertThrows(IllegalArgumentException.class, () -> pool.fetch(f, -1));
        assertThrows(IllegalArgumentException.class, () -> pool.fetch(f, 10));
        assertThrows(NullPointerException.class, () -> pool.fetch(null, 0));
    }
}
