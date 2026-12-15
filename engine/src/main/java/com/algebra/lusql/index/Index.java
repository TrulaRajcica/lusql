package com.algebra.lusql.index;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.storage.RID;
import java.util.List;

/**
 * Indeks nad jednim stupcem: preslikava ključ (SQL vrijednost) u RID-ove redova.
 *
 * <p>Ugovor:
 * <ul>
 *   <li>Ključ je SQL vrijednost stupca (carrier iz Type: Long, String ili Boolean).</li>
 *   <li>NULL ključevi se NE indeksiraju: insert(null, rid) i delete(null, rid) ne rade ništa,
 *       lookup(null) vraća praznu listu. Zato x = NULL i IS [NOT] NULL nikad ne idu kroz indeks.</li>
 *   <li>Ne-null ključ koji nije Long/String/Boolean baca IllegalArgumentException.</li>
 *   <li>Duplikati ključa su normalni; RID-ovi pod istim ključem drže se uzlazno po slotu.</li>
 *   <li>Narušena invarijanta (dupli par, brisanje nepostojećeg para) baca IllegalStateException
 *       i ne mijenja stanje.</li>
 *   <li>Ključevi se uspoređuju isključivo preko equals()/hashCode() odnosno Values.compare.</li>
 * </ul>
 */
public interface Index {

    /** Vrsta ovog indeksa. */
    IndexKind kind();

    /**
     * Dodaje par (key, rid). NULL ključ se ignorira; rid nikad ne smije biti null.
     *
     * @throws IllegalStateException ako par već postoji ("duplicate index entry: ...")
     */
    void insert(Object key, RID rid);

    /**
     * Uklanja točno jedan par (key, rid). NULL ključ se ignorira; rid nikad ne smije biti null.
     *
     * @throws IllegalStateException ako par ne postoji ("missing index entry: ...")
     */
    void delete(Object key, RID rid);

    /**
     * Vraća RID-ove s ključem jednakim zadanom, uzlazno po slotu, kao nepromjenjivu kopiju.
     * lookup(null) vraća praznu listu.
     */
    List<RID> lookup(Object key);

    /** Podržava li indeks upite po rasponu. */
    boolean supportsRange();

    /**
     * RID-ovi s ključem u rasponu; null granica znači neograničeno s te strane (nikad SQL NULL).
     * Rezultat je uzlazno po ključu, unutar ključa po slotu, kao nepromjenjiva kopija.
     * Prazan interval daje praznu listu bez iznimke.
     *
     * @throws UnsupportedOperationException ako indeks ne podržava raspon
     */
    List<RID> range(Object lo, boolean loInclusive, Object hi, boolean hiInclusive);

    /** Broj (key, rid) parova u indeksu. */
    int size();
}
