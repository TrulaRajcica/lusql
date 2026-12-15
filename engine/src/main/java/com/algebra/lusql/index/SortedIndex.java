package com.algebra.lusql.index;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Uređeni indeks nad TreeMap-om (BTREE): ključ -> popis RID-ova sortiran po slotu.
 * Poredak ključeva je isti kao u WHERE (Values.compare). Podržava jednakost i raspon.
 */
public final class SortedIndex implements Index {

    private final TreeMap<Object, List<RID>> map = new TreeMap<>(Values::compare);
    private int size = 0;

    public SortedIndex() {
    }

    @Override
    public IndexKind kind() {
        return IndexKind.BTREE;
    }

    private static void checkType(Object key) {
        if (!(key instanceof Long || key instanceof String || key instanceof Boolean)) {
            throw new IllegalArgumentException(
                    "unsupported index key type: " + key.getClass().getSimpleName());
        }
    }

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
        return true;
    }

    @Override
    public List<RID> range(Object lo, boolean loInclusive, Object hi, boolean hiInclusive) {
        if (lo != null) {
            checkType(lo);
        }
        if (hi != null) {
            checkType(hi);
        }
        NavigableMap<Object, List<RID>> view;
        if (lo == null && hi == null) {
            view = map;
        } else if (hi == null) {
            view = map.tailMap(lo, loInclusive);
        } else if (lo == null) {
            view = map.headMap(hi, hiInclusive);
        } else {
            int c = Values.compare(lo, hi);
            if (c > 0 || (c == 0 && !(loInclusive && hiInclusive))) {
                return List.of();
            }
            view = map.subMap(lo, loInclusive, hi, hiInclusive);
        }
        List<RID> out = new ArrayList<>();
        for (Map.Entry<Object, List<RID>> e : view.entrySet()) {
            out.addAll(e.getValue());
        }
        return List.copyOf(out);
    }

    @Override
    public int size() {
        return size;
    }
}
