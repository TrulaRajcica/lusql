package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * S-803: neuspjelo čitanje s diska pri promašaju ne smije izbaciti stranicu ni promijeniti
 * statistiku poola; evictions broji samo stvarno izvršena izbacivanja.
 */
class BufferPoolReadFailureTest {

    @TempDir
    Path dir;

    private final List<PageFile> opened = new ArrayList<>();

    @AfterEach
    void closeFiles() {
        for (PageFile f : opened) {
            f.close();
        }
    }

    /** PageFile s n zapisanih stranica; stranica i ima putInt(0, i). */
    private PageFile pages(String name, int n) {
        PageFile f = PageFile.open(dir.resolve(name));
        opened.add(f);
        for (int i = 0; i < n; i++) {
            byte[] buf = new byte[PageFile.PAGE_SIZE];
            new Page(f, i, buf).putInt(0, i);
            f.write(i, buf);
        }
        return f;
    }

    /** Skraćuje datoteku zasebnim kanalom; pageCount u PageFile ostaje keširan. */
    private static void truncateTo(Path path, int pages) throws IOException {
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.WRITE)) {
            ch.truncate((long) pages * PageFile.PAGE_SIZE);
        }
    }

    private static void touch(BufferPool pool, PageFile f, int id) {
        Page p = pool.fetch(f, id);
        pool.unpin(p, false);
    }

    private static void assertEofFailure(BufferPool pool, PageFile f, int id) {
        UncheckedIOException e = assertThrows(UncheckedIOException.class, () -> pool.fetch(f, id));
        assertInstanceOf(EOFException.class, e.getCause());
    }

    // (1)
    @Test
    void failedReadInFullPoolLeavesPoolAndStatsUnchanged() throws IOException {
        PageFile f = pages("full.pg", 3);
        BufferPool pool = new BufferPool(2);
        touch(pool, f, 0);
        touch(pool, f, 1);

        List<PageKey> keys = pool.residentKeys();
        long hits = pool.hits();
        long misses = pool.misses();
        long evictions = pool.evictions();
        int maxResident = pool.maxResidentCount();

        truncateTo(f.path(), 2);
        assertEquals(3, f.pageCount());

        assertEofFailure(pool, f, 2);

        assertEquals(keys, pool.residentKeys());
        assertEquals(hits, pool.hits());
        assertEquals(misses, pool.misses());
        assertEquals(evictions, pool.evictions());
        assertEquals(maxResident, pool.maxResidentCount());
        assertTrue(pool.isResident(f, 0));
        assertTrue(pool.isResident(f, 1));
        assertFalse(pool.isResident(f, 2));
        assertEquals(2, pool.residentCount());

        long readsBefore = f.reads();
        Page p0 = pool.fetch(f, 0);
        assertEquals(0, p0.getInt(0));
        pool.unpin(p0, false);
        assertEquals(hits + 1, pool.hits());
        assertEquals(misses, pool.misses());
        assertEquals(evictions, pool.evictions());
        assertEquals(readsBefore, f.reads());
    }

    // (2)
    @Test
    void failedReadInNonFullPoolLeavesStatsUnchanged() throws IOException {
        PageFile f = pages("partial.pg", 3);
        BufferPool pool = new BufferPool(4);
        touch(pool, f, 0);
        touch(pool, f, 1);

        List<PageKey> keys = pool.residentKeys();
        int resident = pool.residentCount();
        long misses = pool.misses();
        long evictions = pool.evictions();
        int maxResident = pool.maxResidentCount();

        truncateTo(f.path(), 2);
        assertEofFailure(pool, f, 2);

        assertEquals(resident, pool.residentCount());
        assertEquals(misses, pool.misses());
        assertEquals(evictions, pool.evictions());
        assertEquals(maxResident, pool.maxResidentCount());
        assertEquals(keys, pool.residentKeys());
        assertFalse(pool.isResident(f, 2));
    }

    // (3)
    @Test
    void exhaustedPoolStillThrowsWithoutReading() {
        PageFile f = pages("pinned.pg", 3);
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
        assertEquals(reads, f.reads());
        assertEquals(keys, pool.residentKeys());
        assertEquals(h, pool.hits());
        assertEquals(m, pool.misses());
        assertEquals(ev, pool.evictions());
        assertEquals(2, pool.residentCount());
    }

    // (4)
    @Test
    void normalMissInFullPoolEvictsLruUnpinnedPage() {
        PageFile f = pages("normal.pg", 4);
        BufferPool pool = new BufferPool(2);
        touch(pool, f, 0);
        touch(pool, f, 1);
        long misses = pool.misses();
        long evictions = pool.evictions();

        Page p2 = pool.fetch(f, 2);
        assertEquals(2, p2.getInt(0));
        assertEquals(misses + 1, pool.misses());
        assertEquals(evictions + 1, pool.evictions());
        assertFalse(pool.isResident(f, 0));
        assertEquals(List.of(new PageKey(f, 1), new PageKey(f, 2)), pool.residentKeys());
        assertEquals(2, pool.residentCount());

        // LRU kraj je prikvačen (2 je MRU, ali 1 se osvježi): žrtva je prvi neprikvačeni od LRU
        touch(pool, f, 1); // poredak: 2 (prikvačena), 1
        Page p3 = pool.fetch(f, 3);
        assertEquals(3, p3.getInt(0));
        assertEquals(misses + 2, pool.misses());
        assertEquals(evictions + 2, pool.evictions());
        assertTrue(pool.isResident(f, 2));
        assertFalse(pool.isResident(f, 1));
        assertEquals(List.of(new PageKey(f, 2), new PageKey(f, 3)), pool.residentKeys());
        assertTrue(pool.residentCount() <= pool.capacity());
        pool.unpin(p2, false);
        pool.unpin(p3, false);
    }
}
