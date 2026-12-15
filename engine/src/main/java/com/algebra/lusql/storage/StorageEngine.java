package com.algebra.lusql.storage;

import java.util.Iterator;

/**
 * Jedini put do redova za sve slojeve iznad. Ugovor:
 * <ul>
 *   <li>RID-ovi su stabilni: slotovi rastu 0,1,2,... po tablici i nikad se ne koriste ponovno.</li>
 *   <li>Brisanje je tombstone: slot ostaje, ostali RID-ovi ostaju valjani; nikad List.remove.</li>
 *   <li>Redovi koji se vraćaju su KOPIJE duljine trenutne arity iz Cataloga; redovi zapisani
 *       prije ALTER ADD COLUMN čitaju nove stupce kao null (NULL-padding).</li>
 *   <li>null element = SQL NULL.</li>
 *   <li>Sve greške su {@link StorageException} s formatima poruka definiranima u toj klasi;
 *       iznimka je {@link RowTooLargeException} ("row too large: ...") koju baca pohrana s
 *       ograničenom veličinom reda (trajna pohrana) za red koji ne stane u stranicu.</li>
 * </ul>
 */
public interface StorageEngine {

    /**
     * Provjerava smije li se red zapisati (arity, tip, veličina) BEZ ikakvog zapisa, pa se
     * višeredne naredbe mogu odbiti prije prvog zapisa. Zadano ne radi ništa (in-memory pohrana
     * nema ograničenje veličine reda).
     * @throws StorageException NO_SUCH_TABLE; ARITY_MISMATCH
     * @throws RowTooLargeException ako red ne stane u stranicu
     */
    default void checkRow(String table, Object[] row) {
    }

    /**
     * Otvara pohranu redova za tablicu koja postoji u Catalogu.
     * @throws StorageException TABLE_EXISTS ako pohrana već postoji
     */
    void createTable(String table);

    /**
     * Uklanja pohranu redova tablice.
     * @throws StorageException NO_SUCH_TABLE ako pohrana ne postoji
     */
    void dropTable(String table);

    /**
     * Dodaje red i vraća novi RID (sljedeći slot; slotovi se nikad ne koriste ponovno).
     * @throws StorageException NO_SUCH_TABLE; ARITY_MISMATCH ako duljina ne odgovara arity
     */
    RID insert(String table, Object[] row);

    /**
     * Vraća kopiju reda duljine trenutne arity; stupci dodani nakon zapisa čitaju se kao null.
     * @throws StorageException NO_SUCH_TABLE; NO_SUCH_ROW ako je slot nepostojeći ili obrisan
     */
    Object[] get(String table, RID rid);

    /**
     * Briše red tombstoneom: slot ostaje, ostali RID-ovi ostaju valjani.
     * @throws StorageException NO_SUCH_TABLE; NO_SUCH_ROW ako je slot nepostojeći ili već obrisan
     */
    void delete(String table, RID rid);

    /**
     * Zamjenjuje vrijednosti reda; RID ostaje isti.
     * @throws StorageException NO_SUCH_TABLE; NO_SUCH_ROW; ARITY_MISMATCH
     */
    void update(String table, RID rid, Object[] row);

    /**
     * Lazy iterator po živim redovima u rastućem redoslijedu slotova; preskače obrisane.
     * Redovi su kopije duljine trenutne arity.
     * @throws StorageException NO_SUCH_TABLE
     */
    Iterator<Row> scan(String table);
}
