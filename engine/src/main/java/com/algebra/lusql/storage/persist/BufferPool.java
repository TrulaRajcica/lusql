package com.algebra.lusql.storage.persist;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Ograničena predmemorija stranica (buffer pool) s LRU izbacivanjem, pinovima i write-through
 * politikom pisanja.
 *
 * <p><b>Zašto je pool ograničen:</b> baza može biti veća od memorije, pa se u memoriji drži
 * najviše {@link #capacity()} stranica. Broj rezidentnih stranica nikad ne prelazi kapacitet, ni
 * prolazno: kad je pool pun, žrtva se izbacuje PRIJE umetanja nove stranice.
 *
 * <p><b>LRU:</b> okviri su u {@link LinkedHashMap} u access-orderu (od najdavnije do najskorije
 * korištene stranice). Pogodak u {@link #fetch} pomiče okvir na MRU kraj; pri promašaju u punom
 * poolu izbacuje se prvi NEPRIKVAČENI okvir gledano od LRU kraja. Metode za promatranje
 * ({@link #pinCount}, {@link #isResident}, {@link #residentKeys}) ne mijenjaju LRU poredak.
 *
 * <p><b>Pinovi:</b> svaki {@link #fetch}/{@link #allocate} prikvači stranicu (pinCount++), a
 * {@link #unpin} je otkvači. Prikvačena stranica se nikad ne izbacuje; ako su sve prikvačene,
 * promašaj baca IllegalStateException bez promjene stanja.
 *
 * <p>Neuspjelo čitanje pri promašaju ne mijenja pool ni statistiku; evictions broji samo
 * izvršena izbacivanja.
 *
 * <p><b>Write-through (odluka faze 7):</b> {@code unpin(page, true)} odmah zapisuje stranicu u
 * datoteku. Zato nijedna stranica u poolu nikad nije prljava, izbacivanje nikad ne piše i ne može
 * izgubiti promjenu, a svaka potvrđena promjena je u datoteci (OS) prije povratka, što preživljava
 * kill procesa. fsync nije posao poola.
 *
 * <p>Pool nije siguran za višenitni rad.
 */
public final class BufferPool {

    private static final class Frame {
        final Page page;
        int pinCount;

        Frame(Page page) {
            this.page = page;
        }
    }

    private final int capacity;
    /** Okviri u access-orderu: od LRU prema MRU. get() ovdje pomiče okvir na MRU. */
    private final LinkedHashMap<PageKey, Frame> lru = new LinkedHashMap<>(16, 0.75f, true);
    /** Isti okviri, za pregled bez diranja LRU poretka. */
    private final Map<PageKey, Frame> index = new HashMap<>();

    private long hits;
    private long misses;
    private long evictions;
    private int maxResidentCount;

    public BufferPool(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("buffer pool capacity must be >= 1");
        }
        this.capacity = capacity;
    }

    /** Vraća prikvačenu stranicu; pri promašaju je učitava s diska (uz eventualno izbacivanje). */
    public Page fetch(PageFile file, int pageId) {
        Objects.requireNonNull(file, "file");
        if (pageId < 0 || pageId >= file.pageCount()) {
            throw new IllegalArgumentException("no such page: " + file.path() + "#" + pageId);
        }
        PageKey key = new PageKey(file, pageId);
        if (index.containsKey(key)) {
            Frame frame = lru.get(key); // pomiče na MRU
            hits++;
            frame.pinCount++;
            return frame.page;
        }
        // (1) žrtva se samo odabire; ništa se ne mijenja dok čitanje ne uspije
        PageKey victim = null;
        if (lru.size() >= capacity) {
            victim = findVictim();
        }
        // (2) iznimka iz čitanja se propušta bez ikakve promjene stanja poola
        byte[] buf = new byte[PageFile.PAGE_SIZE];
        file.read(pageId, buf);
        // (3) tek sada se izbacivanje stvarno izvršava
        if (victim != null) {
            lru.remove(victim);
            index.remove(victim);
            evictions++;
        }
        // (4)
        misses++;
        Frame frame = new Frame(new Page(file, pageId, buf));
        frame.pinCount = 1;
        lru.put(key, frame);
        index.put(key, frame);
        maxResidentCount = Math.max(maxResidentCount, lru.size());
        return frame.page;
    }

    /** Dodaje novu (nultu) stranicu u datoteku i vraća je prikvačenu (broji se kao promašaj). */
    public Page allocate(PageFile file) {
        Objects.requireNonNull(file, "file");
        int id = file.allocate();
        return fetch(file, id);
    }

    /** Otkvači stranicu; ako je dirty, odmah je zapisuje u datoteku (write-through). */
    public void unpin(Page page, boolean dirty) {
        Objects.requireNonNull(page, "page");
        PageKey key = new PageKey(page.file(), page.pageId());
        Frame frame = index.get(key);
        if (frame == null || frame.page != page || frame.pinCount <= 0) {
            throw new IllegalStateException("page not pinned: " + page.file().path() + "#"
                    + page.pageId());
        }
        if (dirty) {
            page.file().write(page.pageId(), page.data());
        }
        frame.pinCount--;
    }

    /** Uklanja sve okvire datoteke (nije izbacivanje); prikvačena stranica -> bez promjene. */
    public void discard(PageFile file) {
        Objects.requireNonNull(file, "file");
        List<PageKey> victims = new ArrayList<>();
        for (Map.Entry<PageKey, Frame> e : lru.entrySet()) {
            if (e.getKey().file() == file) {
                if (e.getValue().pinCount > 0) {
                    throw new IllegalStateException("cannot discard pinned page: " + file.path()
                            + "#" + e.getKey().pageId());
                }
                victims.add(e.getKey());
            }
        }
        for (PageKey k : victims) {
            lru.remove(k);
            index.remove(k);
        }
    }

    /**
     * Prvi neprikvačeni ključ gledano od LRU kraja, bez uklanjanja (iteracija po entrySet ne
     * mijenja access-order). Ako su sve stranice prikvačene, baca IllegalStateException.
     */
    private PageKey findVictim() {
        for (Map.Entry<PageKey, Frame> e : lru.entrySet()) {
            if (e.getValue().pinCount == 0) {
                return e.getKey();
            }
        }
        throw new IllegalStateException("buffer pool exhausted: all " + capacity
                + " pages pinned");
    }

    public int capacity() {
        return capacity;
    }

    public int residentCount() {
        return lru.size();
    }

    public int maxResidentCount() {
        return maxResidentCount;
    }

    public int pinCount(PageFile file, int pageId) {
        Frame frame = index.get(new PageKey(file, pageId));
        return frame == null ? 0 : frame.pinCount;
    }

    public boolean isResident(PageFile file, int pageId) {
        return index.containsKey(new PageKey(file, pageId));
    }

    public long hits() {
        return hits;
    }

    public long misses() {
        return misses;
    }

    public long evictions() {
        return evictions;
    }

    /** Nepromjenjiva lista ključeva od LRU prema MRU. */
    public List<PageKey> residentKeys() {
        return List.copyOf(lru.keySet());
    }

    public void resetStats() {
        hits = 0;
        misses = 0;
        evictions = 0;
        maxResidentCount = lru.size();
    }
}
