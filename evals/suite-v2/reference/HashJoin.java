package com.algebra.lusql.executor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Referentno rješenje eval slučaja E2 (suite-v2). Nije dio enginea; služi samo validaciji skrivenih testova. */
public final class HashJoin {

    private HashJoin() {
    }

    public static List<Object[]> join(List<Object[]> left, int leftKey, List<Object[]> right, int rightKey) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        Map<Object, List<Object[]>> byKey = new HashMap<>();
        for (Object[] r : right) {
            Object k = r[rightKey];
            if (k == null) {
                continue;
            }
            byKey.computeIfAbsent(k, x -> new ArrayList<>()).add(r);
        }
        List<Object[]> out = new ArrayList<>();
        for (Object[] l : left) {
            Object k = l[leftKey];
            if (k == null) {
                continue;
            }
            List<Object[]> matches = byKey.get(k);
            if (matches == null) {
                continue;
            }
            for (Object[] r : matches) {
                Object[] row = Arrays.copyOf(l, l.length + r.length);
                System.arraycopy(r, 0, row, l.length, r.length);
                out.add(row);
            }
        }
        return out;
    }
}
