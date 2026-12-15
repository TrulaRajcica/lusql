package com.algebra.lusql.index;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Dekorator nad StorageEngine koji je JEDINI put pisanja redova za slojeve iznad i drži
 * svaki registrirani indeks u skladu sa svakom mutacijom.
 *
 * <p>Pravila:
 * <ul>
 *   <li>Mutacije su validate-then-apply: prvo provjera tipova novih ključeva indeksa, zatim
 *       delegat (koji baca prije ikakve promjene), tek zatim indeksi.</li>
 *   <li>CREATE INDEX ide u dva koraka: {@link #prepareIndex} gradi i puni indeks bez
 *       registracije, {@link PreparedIndex#commit()} ga registrira.</li>
 *   <li>Pozicija stupca računa se pri svakoj upotrebi iz Cataloga (nikad keširani int),
 *       pa ALTER ADD COLUMN ne kvari indekse.</li>
 *   <li>DROP TABLE i CREATE TABLE uklanjaju sve registrirane indekse tablice: nakon DROP pa
 *       CREATE slotovi kreću od 0, pa bi zaostali indeks tiho adresirao nove redove.</li>
 * </ul>
 */
public final class IndexedStorage implements StorageEngine {

    private record Entry(IndexDef def, Index index) {
    }

    private final Catalog catalog;
    private final StorageEngine delegate;
    private final Map<String, Entry> indexes = new LinkedHashMap<>();

    public IndexedStorage(Catalog catalog, StorageEngine delegate) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /** Pozicija stupca indeksa po trenutnoj shemi. */
    private int columnOf(IndexDef def) {
        return catalog.get(def.table()).indexOf(def.column());
    }

    private List<Entry> entriesOf(String table) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : indexes.values()) {
            if (e.def().table().equals(table)) {
                out.add(e);
            }
        }
        return out;
    }

    private void removeIndexesOf(String table) {
        indexes.values().removeIf(e -> e.def().table().equals(table));
    }

    /**
     * Provjerava ključeve reda za sve indekse tablice PRIJE ikakvog zapisa. Ključevi izvan
     * duljine reda se preskaču, pa delegat i dalje javlja ARITY_MISMATCH.
     *
     * @throws IllegalArgumentException "unsupported index key type: &lt;Tip&gt;"
     */
    private void checkKeys(String table, Object[] row) {
        if (row == null) {
            return; // delegat baca NPE kao i prije
        }
        for (Entry e : entriesOf(table)) {
            int col = columnOf(e.def());
            if (col >= row.length) {
                continue;
            }
            Object key = row[col];
            if (key != null
                    && !(key instanceof Long || key instanceof String || key instanceof Boolean)) {
                throw new IllegalArgumentException(
                        "unsupported index key type: " + key.getClass().getSimpleName());
            }
        }
    }

    /**
     * Izgrađen i napunjen indeks koji još nije registriran. {@link #commit()} ga registrira.
     */
    public static final class PreparedIndex {
        private final IndexedStorage owner;
        private final IndexDef def;
        private final Index index;
        private boolean committed = false;

        private PreparedIndex(IndexedStorage owner, IndexDef def, Index index) {
            this.owner = owner;
            this.def = def;
            this.index = index;
        }

        public IndexDef def() {
            return def;
        }

        /**
         * Registrira indeks.
         *
         * @throws IllegalStateException "index already committed: &lt;ime&gt;" pri drugom pozivu
         * @throws IllegalArgumentException "index already exists: &lt;ime&gt;" ako je ime u
         *         međuvremenu registrirano (bez promjene)
         */
        public void commit() {
            if (committed) {
                throw new IllegalStateException("index already committed: " + def.name());
            }
            if (owner.indexes.containsKey(def.name())) {
                throw new IllegalArgumentException("index already exists: " + def.name());
            }
            owner.indexes.put(def.name(), new Entry(def, index));
            committed = true;
        }
    }

    /**
     * Stvara indeks i puni ga (backfill) jednim prolazom po živim redovima, ali ga NE registrira.
     * Neuspjeh ne mijenja ništa.
     */
    public PreparedIndex prepareIndex(IndexDef def) {
        Objects.requireNonNull(def, "def");
        if (indexes.containsKey(def.name())) {
            throw new IllegalArgumentException("index already exists: " + def.name());
        }
        Index idx = switch (def.kind()) {
            case HASH -> new HashIndex();
            case BTREE -> new SortedIndex();
        };
        Iterator<Row> it = delegate.scan(def.table()); // NO_SUCH_TABLE
        int col = columnOf(def); // NO_SUCH_COLUMN
        while (it.hasNext()) {
            Row r = it.next();
            idx.insert(r.get(col), r.rid()); // NULL ključ se po ugovoru preskače
        }
        return new PreparedIndex(this, def, idx);
    }

    /**
     * Stvara indeks i puni ga (backfill) jednim prolazom po živim redovima. Registrira se tek
     * nakon uspješne izgradnje.
     */
    public void createIndex(IndexDef def) {
        prepareIndex(def).commit();
    }

    public Optional<Index> index(String name) {
        Entry e = indexes.get(name);
        return e == null ? Optional.empty() : Optional.of(e.index());
    }

    public List<IndexDef> indexDefs(String table) {
        List<IndexDef> out = new ArrayList<>();
        for (Entry e : entriesOf(table)) {
            out.add(e.def());
        }
        return List.copyOf(out);
    }

    /**
     * Provjerava da je svaki indeks tablice točno u skladu sa živim redovima.
     *
     * @throws IllegalStateException "index out of sync: &lt;ime&gt;"
     */
    public void verify(String table) {
        for (Entry e : entriesOf(table)) {
            int col = columnOf(e.def());
            int expected = 0;
            Iterator<Row> it = delegate.scan(table);
            while (it.hasNext()) {
                Row r = it.next();
                Object key = r.get(col);
                if (key == null) {
                    continue;
                }
                expected++;
                if (!e.index().lookup(key).contains(r.rid())) {
                    throw new IllegalStateException("index out of sync: " + e.def().name());
                }
            }
            if (e.index().size() != expected) {
                throw new IllegalStateException("index out of sync: " + e.def().name());
            }
        }
    }

    @Override
    public void createTable(String table) {
        delegate.createTable(table);
        removeIndexesOf(table); // nova tablica nikad ne nasljeđuje indekse
    }

    @Override
    public void dropTable(String table) {
        delegate.dropTable(table); // NO_SUCH_TABLE -> ništa se ne mijenja
        removeIndexesOf(table);
    }

    /** Delegira provjeru reda unutarnjoj pohrani; indeksi se ne diraju. */
    @Override
    public void checkRow(String table, Object[] row) {
        delegate.checkRow(table, row);
    }

    @Override
    public RID insert(String table, Object[] row) {
        checkKeys(table, row); // prije ikakvog zapisa
        RID rid = delegate.insert(table, row);
        for (Entry e : entriesOf(table)) {
            e.index().insert(row[columnOf(e.def())], rid);
        }
        return rid;
    }

    @Override
    public Object[] get(String table, RID rid) {
        return delegate.get(table, rid);
    }

    @Override
    public void delete(String table, RID rid) {
        Object[] old = delegate.get(table, rid); // NO_SUCH_ROW prije promjene
        delegate.delete(table, rid);
        for (Entry e : entriesOf(table)) {
            e.index().delete(old[columnOf(e.def())], rid);
        }
    }

    @Override
    public void update(String table, RID rid, Object[] row) {
        checkKeys(table, row); // novi ključevi prije ikakvog zapisa
        Object[] old = delegate.get(table, rid); // NO_SUCH_ROW prije promjene
        delegate.update(table, rid, row); // NO_SUCH_ROW / ARITY_MISMATCH prije promjene
        for (Entry e : entriesOf(table)) {
            int col = columnOf(e.def());
            e.index().delete(old[col], rid);
            e.index().insert(row[col], rid);
        }
    }

    @Override
    public Iterator<Row> scan(String table) {
        return delegate.scan(table);
    }
}
