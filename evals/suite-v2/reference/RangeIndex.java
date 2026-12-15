package com.algebra.lusql.index;

import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.storage.RID;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/** Referentno rješenje eval slučaja E3 (suite-v2). Nije dio enginea; služi samo validaciji skrivenih testova. */
public final class RangeIndex {

    private static final Comparator<RID> BY_SLOT = Comparator.comparingInt(RID::slot);

    private final TreeMap<Object, TreeSet<RID>> map = new TreeMap<>(Values::compare);
    private final TreeSet<RID> nullKeys = new TreeSet<>(BY_SLOT);
    private int size;

    public RangeIndex() {
    }

    public void insert(Object key, RID rid) {
        Objects.requireNonNull(rid, "rid");
        boolean added = key == null ? nullKeys.add(rid)
                : map.computeIfAbsent(key, k -> new TreeSet<>(BY_SLOT)).add(rid);
        if (added) {
            size++;
        }
    }

    public boolean remove(Object key, RID rid) {
        Objects.requireNonNull(rid, "rid");
        boolean removed;
        if (key == null) {
            removed = nullKeys.remove(rid);
        } else {
            TreeSet<RID> set = map.get(key);
            if (set == null) {
                return false;
            }
            removed = set.remove(rid);
            if (set.isEmpty()) {
                map.remove(key);
            }
        }
        if (removed) {
            size--;
        }
        return removed;
    }

    public List<RID> lookup(Object key) {
        if (key == null) {
            return new ArrayList<>();
        }
        TreeSet<RID> set = map.get(key);
        return set == null ? new ArrayList<>() : new ArrayList<>(set);
    }

    public List<RID> range(Object lo, boolean loInclusive, Object hi, boolean hiInclusive) {
        NavigableMap<Object, TreeSet<RID>> sub;
        if (lo != null && hi != null) {
            int c = Values.compare(lo, hi);
            if (c > 0 || (c == 0 && !(loInclusive && hiInclusive))) {
                return new ArrayList<>();
            }
            sub = map.subMap(lo, loInclusive, hi, hiInclusive);
        } else if (lo != null) {
            sub = map.tailMap(lo, loInclusive);
        } else if (hi != null) {
            sub = map.headMap(hi, hiInclusive);
        } else {
            sub = map;
        }
        List<RID> out = new ArrayList<>();
        for (TreeSet<RID> s : sub.values()) {
            out.addAll(s);
        }
        return out;
    }

    public int size() {
        return size;
    }
}
