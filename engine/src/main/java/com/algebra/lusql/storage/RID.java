package com.algebra.lusql.storage;

/**
 * Stabilan identifikator reda: pozicija (slot) reda u tablici.
 * Dodjeljuje se pri insertu i nikad se ne mijenja niti se ponovno koristi.
 */
public record RID(int slot) {
    public RID {
        if (slot < 0) {
            throw new IllegalArgumentException("slot must be >= 0: " + slot);
        }
    }
}
