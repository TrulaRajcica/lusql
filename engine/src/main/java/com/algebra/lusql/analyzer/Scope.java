package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.parser.ColumnRef;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Vidljivi izvori jednog SELECT-a u FROM redoslijedu (izvor 0 = FROM tablica, izvor i = i-ti JOIN).
 * Kanonski spojeni red je konkatenacija redova izvora; izvor i počinje na offset(i), a širina
 * izvora je arity njegove sheme. qualifiers[i] je alias izvora ako postoji, inače ime tablice;
 * kad tablica ima alias, njezino ime nije kvalifikator. Imena su case-sensitive.
 *
 * <p>Nekvalificirano ime koje postoji u više vidljivih izvora je greška ('ambiguous column'),
 * nikad prvi pogodak.
 */
public final class Scope {

    private final List<TableSchema> schemas;
    private final List<String> qualifiers;
    private final int[] offsets;
    private final int width;

    public Scope(List<TableSchema> schemas, List<String> qualifiers) {
        Objects.requireNonNull(schemas, "schemas");
        Objects.requireNonNull(qualifiers, "qualifiers");
        List<TableSchema> s = List.copyOf(schemas);
        List<String> q = List.copyOf(qualifiers);
        if (s.isEmpty() || s.size() != q.size()) {
            throw new IllegalArgumentException("schemas and qualifiers must have the same length >= 1: "
                    + s.size() + " vs " + q.size());
        }
        Set<String> seen = new HashSet<>();
        for (String qualifier : q) {
            if (!seen.add(qualifier)) {
                throw new AnalysisException("duplicate table alias: " + qualifier);
            }
        }
        this.schemas = s;
        this.qualifiers = q;
        this.offsets = new int[s.size()];
        int w = 0;
        for (int i = 0; i < s.size(); i++) {
            offsets[i] = w;
            w += s.get(i).arity();
        }
        this.width = w;
    }

    /** Broj izvora. */
    public int size() {
        return schemas.size();
    }

    /** Pozicija prvog stupca izvora u kanonskom spojenom redu. */
    public int offset(int source) {
        if (source < 0 || source >= offsets.length) {
            throw new IndexOutOfBoundsException("source " + source + " out of range 0.." + (offsets.length - 1));
        }
        return offsets[source];
    }

    /** Ukupna širina kanonskog spojenog reda. */
    public int width() {
        return width;
    }

    /** Prvih n izvora; offseti ostaju isti jer se računaju od izvora 0. */
    public Scope prefix(int n) {
        if (n < 1 || n > schemas.size()) {
            throw new IllegalArgumentException("prefix length must be in 1.." + schemas.size() + ": " + n);
        }
        return new Scope(schemas.subList(0, n), qualifiers.subList(0, n));
    }

    /** Razrješava referencu na izvor i poziciju u kanonskom spojenom redu. */
    public BoundColumn resolve(ColumnRef ref) {
        Objects.requireNonNull(ref, "ref");
        String name = ref.name();
        if (ref.table() != null) {
            String q = ref.table();
            int source = qualifiers.indexOf(q);
            if (source < 0) {
                throw new AnalysisException("no such table or alias: " + q);
            }
            TableSchema schema = schemas.get(source);
            if (!schema.hasColumn(name)) {
                throw new AnalysisException("no such column: " + q + "." + name);
            }
            return column(source, schema.indexOf(name));
        }
        int found = -1;
        for (int i = 0; i < schemas.size(); i++) {
            if (schemas.get(i).hasColumn(name)) {
                if (found >= 0) {
                    throw new AnalysisException("ambiguous column: " + name);
                }
                found = i;
            }
        }
        if (found < 0) {
            throw new AnalysisException("no such column: " + name);
        }
        return column(found, schemas.get(found).indexOf(name));
    }

    private BoundColumn column(int source, int idx) {
        TableSchema schema = schemas.get(source);
        return new BoundColumn(source, offsets[source] + idx, schema.columns().get(idx).type());
    }
}
