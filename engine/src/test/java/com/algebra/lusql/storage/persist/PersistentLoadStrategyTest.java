package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Spec §12 'Correctness under eviction': radni skup je >= 10x veći od poola, a rezultati su
 * jednaki referentnoj InMemoryStorage dok rezidentnih stranica nikad nema više od kapaciteta.
 */
class PersistentLoadStrategyTest {

    private static final int ROWS = 20000;
    private static final int POOL = 16;

    @TempDir
    Path dir;

    private static List<Row> scanAll(StorageEngine s, String table) {
        List<Row> out = new ArrayList<>();
        for (Iterator<Row> it = s.scan(table); it.hasNext(); ) {
            out.add(it.next());
        }
        return out;
    }

    private static void assertSameRows(List<Row> expected, List<Row> actual) {
        assertEquals(expected.size(), actual.size(), "row count");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).rid(), actual.get(i).rid(), "rid at " + i);
            assertArrayEquals(expected.get(i).values(), actual.get(i).values(),
                    "values at " + expected.get(i).rid());
        }
    }

    private static Object[] original(int i) {
        return new Object[] {(long) i, String.format("name-%06d", i), (long) (i % 100)};
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void correctnessUnderEviction() {
        Catalog catalog = new Catalog();
        BufferPool pool = new BufferPool(POOL);
        PersistentStorage persistent = new PersistentStorage(dir, catalog, pool);
        StorageEngine store = persistent;
        StorageEngine ref = new InMemoryStorage(catalog);
        catalog.create(new TableSchema("big", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true),
                new Column("grp", Type.INTEGER, true))));
        store.createTable("big");
        ref.createTable("big");
        try {
            for (int i = 0; i < ROWS; i++) {
                Object[] r = original(i);
                assertEquals(new RID(i), store.insert("big", r));
                ref.insert("big", r);
            }

            // (1) radni skup >= 10x pool
            int pages = persistent.pageCount("big");
            assertTrue(pages >= 160, "pages=" + pages);

            // (2) puni scan uz izbacivanje
            pool.resetStats();
            int count = 0;
            for (Iterator<Row> it = store.scan("big"); it.hasNext(); ) {
                Row row = it.next();
                assertEquals(new RID(count), row.rid());
                assertArrayEquals(original(count), row.values());
                count++;
            }
            assertEquals(ROWS, count);
            assertTrue(pool.maxResidentCount() <= POOL, "max=" + pool.maxResidentCount());
            assertTrue(pool.residentCount() <= POOL);
            assertTrue(pool.evictions() > 0);
            assertTrue(pool.misses() >= pages - POOL,
                    "misses=" + pool.misses() + " pages=" + pages);

            // (3) nasumični get
            Random rnd = new Random(7);
            for (int k = 0; k < 2000; k++) {
                int slot = rnd.nextInt(ROWS);
                assertArrayEquals(original(slot), store.get("big", new RID(slot)));
            }
            assertTrue(pool.maxResidentCount() <= POOL);

            // (4) delete svakog 3., update svakog 7. (dulji name), isto i na referenci
            for (int i = 0; i < ROWS; i += 3) {
                store.delete("big", new RID(i));
                ref.delete("big", new RID(i));
            }
            for (int i = 0; i < ROWS; i += 7) {
                if (i % 3 == 0) {
                    continue;
                }
                Object[] r = {(long) i, String.format("updated-name-%06d-%s", i, "x".repeat(20)),
                        (long) (i % 100)};
                store.update("big", new RID(i), r);
                ref.update("big", new RID(i), r);
            }
            assertSameRows(scanAll(ref, "big"), scanAll(store, "big"));
            assertTrue(pool.maxResidentCount() <= POOL);

            // (5) reopen: učitana samo zaglavlja, ostalo na zahtjev
            persistent.close();
            pool = new BufferPool(POOL);
            persistent = new PersistentStorage(dir, catalog, pool);
            store = persistent;
            assertTrue(pool.misses() <= catalog.tableNames().size(),
                    "misses after open=" + pool.misses());
            assertSameRows(scanAll(ref, "big"), scanAll(store, "big"));
            assertTrue(pool.maxResidentCount() <= POOL);

            // (6) dva uzastopna scana: i drugi ima promašaje
            pages = persistent.pageCount("big");
            pool.resetStats();
            scanAll(store, "big");
            long missesFirst = pool.misses();
            scanAll(store, "big");
            long missesSecond = pool.misses() - missesFirst;
            assertTrue(missesFirst > 0);
            assertTrue(missesSecond > 0, "second scan misses=" + missesSecond);
            assertTrue(pool.hits() + pool.misses() > 0);
            assertTrue(pool.maxResidentCount() <= POOL);
            System.out.println("load strategy: pages=" + pages + " pool=" + POOL
                    + " hits=" + pool.hits() + " misses=" + pool.misses()
                    + " evictions=" + pool.evictions());
        } finally {
            persistent.close();
        }
    }
}
