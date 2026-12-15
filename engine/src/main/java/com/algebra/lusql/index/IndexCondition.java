package com.algebra.lusql.index;

import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.storage.RID;
import java.util.List;

/**
 * Uvjet koji indeks može odgovoriti: jednakost (key != null; lo i hi su tada null) ili raspon s
 * barem jednom ne-null granicom (null granica = neograničeno, nikad SQL NULL). NULL nikad ne ide
 * u indeks, pa uvjet nikad ne pogađa NULL vrijednost (matches(null) == false).
 */
public record IndexCondition(Object key, Object lo, boolean loInclusive, Object hi, boolean hiInclusive) {

    public IndexCondition {
        if (key != null) {
            if (lo != null || hi != null) {
                throw new IllegalArgumentException("equality condition must not have range bounds");
            }
        } else if (lo == null && hi == null) {
            throw new IllegalArgumentException("index condition needs a key or at least one range bound");
        }
    }

    public static IndexCondition equalTo(Object key) {
        if (key == null) {
            throw new IllegalArgumentException("NULL is never an index key");
        }
        return new IndexCondition(key, null, false, null, false);
    }

    public static IndexCondition range(Object lo, boolean loInclusive, Object hi, boolean hiInclusive) {
        return new IndexCondition(null, lo, loInclusive, hi, hiInclusive);
    }

    public boolean isEquality() {
        return key != null;
    }

    /** RID-ovi iz indeksa za ovaj uvjet. */
    public List<RID> probe(Index index) {
        if (isEquality()) {
            return index.lookup(key);
        }
        if (!index.supportsRange()) {
            throw new UnsupportedOperationException("hash index has no range");
        }
        return index.range(lo, loInclusive, hi, hiInclusive);
    }

    /** Je li vrijednost (iz reda) unutar uvjeta; NULL nikad nije. */
    public boolean matches(Object value) {
        if (value == null) {
            return false;
        }
        if (isEquality()) {
            return Values.compare(value, key) == 0;
        }
        if (lo != null) {
            int c = Values.compare(value, lo);
            if (c < 0 || (c == 0 && !loInclusive)) {
                return false;
            }
        }
        if (hi != null) {
            int c = Values.compare(value, hi);
            if (c > 0 || (c == 0 && !hiInclusive)) {
                return false;
            }
        }
        return true;
    }

    /** Tekstualni opis uvjeta nad zadanim stupcem, npr. "age >= 20 AND age <= 40". */
    public String describe(String column) {
        if (isEquality()) {
            return column + " = " + literal(key);
        }
        String lower = lo == null ? null : column + (loInclusive ? " >= " : " > ") + literal(lo);
        String upper = hi == null ? null : column + (hiInclusive ? " <= " : " < ") + literal(hi);
        if (lower != null && upper != null) {
            return lower + " AND " + upper;
        }
        return lower != null ? lower : upper;
    }

    private static String literal(Object v) {
        if (v instanceof Long l) {
            return Long.toString(l);
        }
        if (v instanceof String s) {
            return "'" + s.replace("'", "''") + "'";
        }
        if (v instanceof Boolean b) {
            return b ? "TRUE" : "FALSE";
        }
        return String.valueOf(v);
    }
}
