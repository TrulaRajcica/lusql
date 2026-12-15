package com.algebra.lusql.storage.persist;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.RowTooLargeException;
import com.algebra.lusql.storage.StorageEngine;
import com.algebra.lusql.storage.StorageException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * Trajna pohrana redova na disku: druga implementacija {@link StorageEngine} s istim ugovorom
 * kao {@link com.algebra.lusql.storage.InMemoryStorage} (stabilni uzastopni RID-ovi, tombstone,
 * update na istom RID-u, NULL-padding nakon ALTER-a, lijeni scan).
 *
 * <p><b>Datoteke po tablici:</b> {@code <dir>/<stem>.dir} i {@code <dir>/<stem>.heap}, gdje je
 * {@code stem = }{@link #fileStem(String)} = {@code "t_" + hex(UTF-8 imena)}, pa se imena koja se
 * razlikuju samo po velikim/malim slovima ne sudaraju ni na case-insensitive datotečnom sustavu.
 *
 * <p><b>Raspored .dir:</b> stranica 0 je zaglavlje (DIR_MAGIC na offsetu 0, verzija 1 na
 * offsetu 4, slotCount na offsetu 8, sve int). Unos za slot {@code s} je {@code long} na stranici
 * {@code 1 + s / ENTRIES_PER_DIR_PAGE}, offset {@code (s % ENTRIES_PER_DIR_PAGE) * 8}: vrijednost
 * {@link #TOMBSTONE} znači obrisan red, inače je to adresa {@code ((long) heapPageId << 32) | offset}.
 *
 * <p><b>Raspored .heap:</b> svaka stranica ima int freeOffset na offsetu 0 (0 u svježoj stranici
 * znači 4); od offseta 4 nadalje slijede zapisi {@code int duljina + bajtovi RowCodec.encode}.
 * Red mora stati u jednu stranicu ({@code 4 + len <= PAGE_SIZE - 4}); veći red se odbija s
 * {@link RowTooLargeException} (podklasa IllegalArgumentException) prije ikakvog zapisa
 * (overflow stranice nisu podržane); {@link #checkRow} radi istu provjeru bez zapisa.
 *
 * <p><b>Točke potvrde:</b> insert piše redom (1) zapis na rep heapa, (2) unos direktorija za
 * slot {@code slotCount}, (3) novi {@code slotCount} u zaglavlje. Korak 3 je točka potvrde: prekid
 * prije njega ostavlja red nevidljivim (nikad napola vidljivim), a sljedeći insert ponovno
 * koristi isti slot i prepisuje unos. Update dodaje novi zapis na rep heapa i zatim preusmjeri
 * unos slota (točka potvrde); delete upisuje TOMBSTONE u unos slota.
 *
 * <p><b>Write-through:</b> svaka izmjena stranice odmah ide u datoteku kroz
 * {@link BufferPool#unpin(Page, boolean)}, pa potvrđena promjena preživljava kill procesa. fsync
 * se radi samo u {@link #close()}; gubitak napajanja je izvan opsega.
 *
 * <p><b>Nema kompakcije:</b> obrisani redovi i stare verzije ažuriranih redova ostaju u heapu kao
 * smeće; slotovi se nikad ne koriste ponovno.
 *
 * <p><b>Memorija:</b> po tablici se u memoriji drže samo dvije {@link PageFile} instance i
 * {@code slotCount}; redovi se učitavaju na zahtjev isključivo kroz ograničeni {@link BufferPool}.
 * Istodobno je prikvačena najviše jedna stranica i nijedan pin ne traje preko granice poziva, pa
 * pohrana radi i s poolom kapaciteta 1.
 *
 * <p>Nije sigurna za višenitni ni višeprocesni rad.
 */
public final class PersistentStorage implements StorageEngine, AutoCloseable {

    public static final int ENTRIES_PER_DIR_PAGE = PageFile.PAGE_SIZE / 8;
    public static final long TOMBSTONE = -1L;
    public static final int DIR_MAGIC = 0x4C534449;

    private static final int VERSION = 1;
    private static final int OFF_MAGIC = 0;
    private static final int OFF_VERSION = 4;
    private static final int OFF_SLOT_COUNT = 8;
    /** Početak zapisa u heap stranici (prva 4 bajta su freeOffset). */
    private static final int HEAP_START = 4;
    /** Najveći zapis (duljina + bajtovi) koji stane u jednu heap stranicu. */
    private static final int MAX_RECORD = PageFile.PAGE_SIZE - HEAP_START;

    /** Stanje jedne otvorene tablice: O(1), bez redova i adresa. */
    private static final class TableFiles {
        final PageFile dir;
        final PageFile heap;
        int slotCount;

        TableFiles(PageFile dir, PageFile heap, int slotCount) {
            this.dir = dir;
            this.heap = heap;
            this.slotCount = slotCount;
        }
    }

    private final Path dir;
    private final Catalog catalog;
    private final BufferPool pool;
    private final Map<String, TableFiles> tables = new HashMap<>();
    private boolean closed;

    public PersistentStorage(Path dir, Catalog catalog, BufferPool pool) {
        this.dir = Objects.requireNonNull(dir, "dir");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.pool = Objects.requireNonNull(pool, "pool");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> names = catalog.tableNames();
        Set<String> stems = new HashSet<>();
        for (String t : names) {
            stems.add(fileStem(t));
        }
        deleteOrphans(stems);
        try {
            for (String t : names) {
                tables.put(t, openTable(t));
            }
        } catch (RuntimeException e) {
            for (TableFiles tf : tables.values()) {
                release(tf.dir, e);
                release(tf.heap, e);
            }
            tables.clear();
            closed = true;
            throw e;
        }
    }

    /** Stem datoteka tablice: {@code "t_" + hex(UTF-8 bajtova imena)}. */
    public static String fileStem(String table) {
        Objects.requireNonNull(table, "table");
        return "t_" + HexFormat.of().formatHex(table.getBytes(StandardCharsets.UTF_8));
    }

    /** Broj stranica .dir + .heap datoteke tablice (instrumentacija). */
    public int pageCount(String table) {
        TableFiles tf = table(table);
        return tf.dir.pageCount() + tf.heap.pageCount();
    }

    public BufferPool pool() {
        return pool;
    }

    // ------------------------------------------------------------------ otvaranje i datoteke

    private Path dirPath(String table) {
        return dir.resolve(fileStem(table) + ".dir");
    }

    private Path heapPath(String table) {
        return dir.resolve(fileStem(table) + ".heap");
    }

    /** Briše *.dir i *.heap datoteke čiji stem ne pripada nijednoj tablici (prekinut DROP). */
    private void deleteOrphans(Set<String> stems) {
        List<Path> victims = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                String stem;
                if (name.endsWith(".dir")) {
                    stem = name.substring(0, name.length() - ".dir".length());
                } else if (name.endsWith(".heap")) {
                    stem = name.substring(0, name.length() - ".heap".length());
                } else {
                    continue;
                }
                if (!stems.contains(stem) && Files.isRegularFile(p)) {
                    victims.add(p);
                }
            }
            for (Path p : victims) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Otvara (ili stvara) datoteke tablice i čita SAMO zaglavlje .dir kroz pool. */
    private TableFiles openTable(String table) {
        Path dp = dirPath(table);
        PageFile d = null;
        PageFile h = null;
        try {
            d = PageFile.open(dp);
            h = PageFile.open(heapPath(table));
            int slots;
            if (d.pageCount() == 0) {
                // prekid unutar createTable: tablica je prazna
                initHeader(d);
                slots = 0;
            } else {
                int magic;
                Page p = pool.fetch(d, 0);
                try {
                    magic = p.getInt(OFF_MAGIC);
                    slots = p.getInt(OFF_SLOT_COUNT);
                } finally {
                    pool.unpin(p, false);
                }
                if (magic != DIR_MAGIC || slots < 0 || dirPagesFor(slots) > d.pageCount()) {
                    throw new IllegalStateException("corrupt table file: " + dp);
                }
            }
            return new TableFiles(d, h, slots);
        } catch (RuntimeException e) {
            release(d, e);
            release(h, e);
            throw e;
        }
    }

    /** Najmanji broj stranica .dir potreban za slotCount potvrđenih slotova. */
    private static int dirPagesFor(int slots) {
        return slots == 0 ? 1 : 2 + (slots - 1) / ENTRIES_PER_DIR_PAGE;
    }

    /** Zapisuje zaglavlje s slotCount 0 u praznu .dir datoteku (stranica 0). */
    private void initHeader(PageFile d) {
        Page p = pool.allocate(d);
        boolean dirty = false;
        try {
            if (p.pageId() != 0) {
                throw new IllegalStateException("corrupt table file: " + d.path());
            }
            p.putInt(OFF_MAGIC, DIR_MAGIC);
            p.putInt(OFF_VERSION, VERSION);
            p.putInt(OFF_SLOT_COUNT, 0);
            dirty = true;
        } finally {
            pool.unpin(p, dirty);
        }
    }

    /** Izbacuje okvire datoteke iz poola i zatvara je; greške dodaje kao suppressed. */
    private void release(PageFile f, RuntimeException primary) {
        if (f == null) {
            return;
        }
        try {
            pool.discard(f);
        } catch (RuntimeException e) {
            primary.addSuppressed(e);
        }
        try {
            f.close();
        } catch (RuntimeException e) {
            primary.addSuppressed(e);
        }
    }

    private static void truncate(Path p) {
        try (FileChannel ch = FileChannel.open(p, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            // samo stvaranje / skraćivanje na 0
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ provjere

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("storage closed");
        }
    }

    private TableFiles table(String table) {
        ensureOpen();
        TableFiles tf = tables.get(table);
        if (tf == null || !catalog.exists(table)) {
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE,
                    "no such table: " + table);
        }
        return tf;
    }

    /** Arity, tip (RowCodec) i veličina: sve prije ikakvog zapisa. */
    private byte[] encodeChecked(String table, Object[] row) {
        TableSchema schema = catalog.get(table);
        int n = schema.arity();
        if (row.length != n) {
            throw new StorageException(StorageException.Kind.ARITY_MISMATCH,
                    "arity mismatch: " + table + " expects " + n + " values, got " + row.length);
        }
        byte[] rec = RowCodec.encode(schema, row);
        int need = 4 + rec.length;
        if (need > MAX_RECORD) {
            throw new RowTooLargeException("row too large: " + table + " needs " + need
                    + " bytes, page holds " + MAX_RECORD);
        }
        return rec;
    }

    private static StorageException noSuchRow(String table, int slot) {
        return new StorageException(StorageException.Kind.NO_SUCH_ROW,
                "no such row: " + table + "#" + slot);
    }

    private static IllegalStateException corruptRow(String table, int slot) {
        return new IllegalStateException("corrupt row: " + table + "#" + slot);
    }

    // ------------------------------------------------------------------ stranice

    private static int freeOffset(Page page) {
        int free = page.getInt(0);
        if (free == 0) {
            return HEAP_START;
        }
        if (free < HEAP_START || free > PageFile.PAGE_SIZE) {
            throw new IllegalStateException("corrupt table file: " + page.file().path());
        }
        return free;
    }

    /** Dodaje zapis na rep heapa (jedan write-through zapis stranice) i vraća njegovu adresu. */
    private long appendRecord(TableFiles tf, byte[] rec) {
        int need = 4 + rec.length;
        Page page = null;
        int last = tf.heap.pageCount() - 1;
        if (last >= 0) {
            Page tail = pool.fetch(tf.heap, last);
            boolean keep = false;
            try {
                keep = freeOffset(tail) + need <= PageFile.PAGE_SIZE;
            } finally {
                if (!keep) {
                    pool.unpin(tail, false);
                }
            }
            if (keep) {
                page = tail;
            }
        }
        if (page == null) {
            page = pool.allocate(tf.heap);
        }
        boolean dirty = false;
        try {
            int off = freeOffset(page);
            page.putInt(off, rec.length);
            page.put(off + 4, rec);
            page.putInt(0, off + need);
            dirty = true;
            return ((long) page.pageId() << 32) | off;
        } finally {
            pool.unpin(page, dirty);
        }
    }

    private static int dirPageOf(int slot) {
        return 1 + slot / ENTRIES_PER_DIR_PAGE;
    }

    private static int dirOffsetOf(int slot) {
        return (slot % ENTRIES_PER_DIR_PAGE) * 8;
    }

    private long readDirEntry(TableFiles tf, int slot) {
        Page p = pool.fetch(tf.dir, dirPageOf(slot));
        try {
            return p.getLong(dirOffsetOf(slot));
        } finally {
            pool.unpin(p, false);
        }
    }

    /** Upisuje unos slota (jedan write-through zapis); stranica se alocira ako još ne postoji. */
    private void writeDirEntry(TableFiles tf, int slot, long value) {
        int pid = dirPageOf(slot);
        while (tf.dir.pageCount() <= pid) {
            Page fresh = pool.allocate(tf.dir);
            pool.unpin(fresh, false);
        }
        Page p = pool.fetch(tf.dir, pid);
        boolean dirty = false;
        try {
            p.putLong(dirOffsetOf(slot), value);
            dirty = true;
        } finally {
            pool.unpin(p, dirty);
        }
    }

    /** Točka potvrde inserta: novi slotCount u zaglavlju, tek zatim u memoriji. */
    private void commitSlotCount(TableFiles tf, int slots) {
        Page p = pool.fetch(tf.dir, 0);
        boolean dirty = false;
        try {
            p.putInt(OFF_SLOT_COUNT, slots);
            dirty = true;
        } finally {
            pool.unpin(p, dirty);
        }
        tf.slotCount = slots;
    }

    /** Vraća adresu živog slota ili baca NO_SUCH_ROW. */
    private long liveEntry(String table, TableFiles tf, int slot) {
        if (slot >= tf.slotCount) {
            throw noSuchRow(table, slot);
        }
        long entry = readDirEntry(tf, slot);
        if (entry == TOMBSTONE) {
            throw noSuchRow(table, slot);
        }
        return entry;
    }

    private byte[] readRecord(String table, TableFiles tf, long addr, int slot) {
        int pid = (int) (addr >>> 32);
        int off = (int) addr;
        if (pid < 0 || pid >= tf.heap.pageCount() || off < HEAP_START
                || off > PageFile.PAGE_SIZE - 4) {
            throw corruptRow(table, slot);
        }
        Page p = pool.fetch(tf.heap, pid);
        try {
            int len = p.getInt(off);
            if (len < 0 || len > PageFile.PAGE_SIZE - off - 4) {
                throw corruptRow(table, slot);
            }
            byte[] rec = new byte[len];
            p.get(off + 4, rec);
            return rec;
        } finally {
            pool.unpin(p, false);
        }
    }

    private Object[] decode(String table, byte[] rec, int slot) {
        return RowCodec.decode(catalog.get(table), rec, table, slot);
    }

    // ------------------------------------------------------------------ StorageEngine

    @Override
    public void createTable(String table) {
        ensureOpen();
        if (!catalog.exists(table)) {
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE,
                    "no such table: " + table);
        }
        if (tables.containsKey(table)) {
            throw new StorageException(StorageException.Kind.TABLE_EXISTS,
                    "table already exists: " + table);
        }
        Path dp = dirPath(table);
        Path hp = heapPath(table);
        // svježe datoteke: siroče istog imena nikad ne uskrsava stare redove;
        // .dir prvo, pa prekid ovdje ostavlja .dir duljine 0 = prazna tablica
        truncate(dp);
        truncate(hp);
        PageFile d = null;
        PageFile h = null;
        try {
            d = PageFile.open(dp);
            h = PageFile.open(hp);
            initHeader(d);
        } catch (RuntimeException e) {
            release(d, e);
            release(h, e);
            throw e;
        }
        tables.put(table, new TableFiles(d, h, 0));
    }

    @Override
    public void dropTable(String table) {
        ensureOpen();
        TableFiles tf = tables.get(table);
        if (tf == null) {
            // catalog se namjerno ne provjerava: Executor prvo briše iz cataloga (S-701)
            throw new StorageException(StorageException.Kind.NO_SUCH_TABLE,
                    "no such table: " + table);
        }
        tables.remove(table);
        pool.discard(tf.dir);
        pool.discard(tf.heap);
        tf.dir.close();
        tf.heap.close();
        try {
            Files.deleteIfExists(dirPath(table));
            Files.deleteIfExists(heapPath(table));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Ista provjera kao insert/update (tablica, arity, tip, veličina), bez ikakvog zapisa. */
    @Override
    public void checkRow(String table, Object[] row) {
        table(table);
        Objects.requireNonNull(row);
        encodeChecked(table, row);
    }

    @Override
    public RID insert(String table, Object[] row) {
        TableFiles tf = table(table);
        Objects.requireNonNull(row);
        byte[] rec = encodeChecked(table, row);
        int slot = tf.slotCount;
        long addr = appendRecord(tf, rec);   // 1) heap
        writeDirEntry(tf, slot, addr);       // 2) unos direktorija
        commitSlotCount(tf, slot + 1);       // 3) točka potvrde
        return new RID(slot);
    }

    @Override
    public Object[] get(String table, RID rid) {
        TableFiles tf = table(table);
        Objects.requireNonNull(rid);
        int slot = rid.slot();
        long addr = liveEntry(table, tf, slot);
        return decode(table, readRecord(table, tf, addr, slot), slot);
    }

    @Override
    public void delete(String table, RID rid) {
        TableFiles tf = table(table);
        Objects.requireNonNull(rid);
        int slot = rid.slot();
        if (slot >= tf.slotCount) {
            throw noSuchRow(table, slot);
        }
        Page p = pool.fetch(tf.dir, dirPageOf(slot));
        boolean dirty = false;
        try {
            if (p.getLong(dirOffsetOf(slot)) == TOMBSTONE) {
                throw noSuchRow(table, slot);
            }
            p.putLong(dirOffsetOf(slot), TOMBSTONE); // tombstone: slot ostaje, heap se ne dira
            dirty = true;
        } finally {
            pool.unpin(p, dirty);
        }
    }

    @Override
    public void update(String table, RID rid, Object[] row) {
        TableFiles tf = table(table);
        Objects.requireNonNull(rid);
        Objects.requireNonNull(row);
        int slot = rid.slot();
        liveEntry(table, tf, slot);
        byte[] rec = encodeChecked(table, row);
        // sve provjere su prošle: novi zapis na rep heapa, zatim preusmjeravanje (točka potvrde)
        long addr = appendRecord(tf, rec);
        writeDirEntry(tf, slot, addr);
    }

    @Override
    public Iterator<Row> scan(String table) {
        TableFiles tf = table(table);
        int end = tf.slotCount;
        return new Iterator<>() {
            private int next = 0;
            private long addr;

            /** Lijeno preskače tombstoneove u trenutku posjeta; pamti adresu sljedećeg živog. */
            @Override
            public boolean hasNext() {
                ensureOpen();
                while (next < end) {
                    long entry = readDirEntry(tf, next);
                    if (entry != TOMBSTONE) {
                        addr = entry;
                        return true;
                    }
                    next++;
                }
                return false;
            }

            @Override
            public Row next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                int slot = next++;
                return new Row(new RID(slot), decode(table, readRecord(table, tf, addr, slot), slot));
            }
        };
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        RuntimeException failure = null;
        for (TableFiles tf : tables.values()) {
            for (PageFile f : new PageFile[] {tf.dir, tf.heap}) {
                try {
                    pool.discard(f);
                    f.force();
                } catch (RuntimeException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                } finally {
                    try {
                        f.close();
                    } catch (RuntimeException e) {
                        if (failure == null) {
                            failure = e;
                        } else {
                            failure.addSuppressed(e);
                        }
                    }
                }
            }
        }
        tables.clear();
        if (failure != null) {
            throw failure;
        }
    }
}
