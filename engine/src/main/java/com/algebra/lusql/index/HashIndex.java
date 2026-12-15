package com.algebra.lusql.index;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Hash indeks nad HashMap-om: ključ -> popis RID-ova sortiran po slotu.
 * Služi samo za jednakost (=); raspon nije podržan.
 */
public final class HashIndex implements Index {

    private final Map<Object, List<RID>> map = new HashMap<>();
    private int size = 0;

    public HashIndex() {
    }

    @Override
    public IndexKind kind() {
        return IndexKind.HASH;
    }

    private static void checkType(Object key) {
        if (!(key instanceof Long || key instanceof String || key instanceof Boolean)) {
            throw new IllegalArgumentException(
                    "unsupported index key type: " + key.getClass().getSimpleName());
        }
    }

    /** Pozicija prvog elementa sa slotom >= zadanog (binarno traženje). */
    private static int lowerBound(List<RID> list, int slot) {
        int lo = 0;
        int hi = list.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (list.get(mid).slot() < slot) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    @Override
    public void insert(Object key, RID rid) {
        Objects.requireNonNull(rid, "rid");
        if (key == null) {
            return;
        }
        checkType(key);
        List<RID> list = map.get(key);
        if (list == null) {
            list = new ArrayList<>();
            list.add(rid);
            map.put(key, list);
            size++;
            return;
        }
        int pos = lowerBound(list, rid.slot());
        if (pos < list.size() && list.get(pos).equals(rid)) {
            throw new IllegalStateException("duplicate index entry: " + key + " -> " + rid.slot());
        }
        list.add(pos, rid);
        size++;
    }

    @Override
    public void delete(Object key, RID rid) {
        Objects.requireNonNull(rid, "rid");
        if (key == null) {
            return;
        }
        checkType(key);
        List<RID> list = map.get(key);
        int pos = list == null ? -1 : lowerBound(list, rid.slot());
        if (list == null || pos >= list.size() || !list.get(pos).equals(rid)) {
            throw new IllegalStateException("missing index entry: " + key + " -> " + rid.slot());
        }
        list.remove(pos);
        if (list.isEmpty()) {
            map.remove(key);
        }
        size--;
    }

    @Override
    public List<RID> lookup(Object key) {
        if (key == null) {
            return List.of();
        }
        checkType(key);
        List<RID> list = map.get(key);
        return list == null ? List.of() : List.copyOf(list);
    }

    @Override
    public boolean supportsRange() {
        return false;
    }

    @Override
    public List<RID> range(Object lo, boolean loInclusive, Object hi, boolean hiInclusive) {
        if (lo != null) {
            checkType(lo);
        }
        if (hi != null) {
            checkType(hi);
        }
        throw new UnsupportedOperationException("hash index has no range");
    }

    @Override
    public int size() {
        return size;
    }
}
