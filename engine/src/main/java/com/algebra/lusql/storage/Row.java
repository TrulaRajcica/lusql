package com.algebra.lusql.storage;

import java.util.Arrays;
import java.util.Objects;

/**
 * Nepromjenjiv red: RID + vrijednosti. Element null je SQL NULL.
 */
public record Row(RID rid, Object[] values) {
    public Row {
        Objects.requireNonNull(rid);
        Objects.requireNonNull(values);
        values = values.clone();
    }

    @Override
    public Object[] values() {
        return values.clone();
    }

    public Object get(int i) {
        return values[i];
    }

    public int arity() {
        return values.length;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Row other)) return false;
        return rid.equals(other.rid) && Arrays.equals(values, other.values);
    }

    @Override
    public int hashCode() {
        return 31 * rid.hashCode() + Arrays.hashCode(values);
    }

    @Override
    public String toString() {
        return "Row[" + rid.slot() + "]" + Arrays.toString(values);
    }
}
