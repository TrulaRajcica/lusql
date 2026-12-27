package com.algebra.lusql.executor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Rezultat izvršenja naredbe s determinističkim tekstualnim prikazom. */
public final class Result {

    public enum Kind { OK, INSERTED, UPDATED, DELETED, ROWS }

    private final Kind kind;
    private final int count;
    private final List<String> columns;
    private final List<Object[]> rows;

    private Result(Kind kind, int count, List<String> columns, List<Object[]> rows) {
        this.kind = kind;
        this.count = count;
        this.columns = columns;
        this.rows = rows;
    }

    public static Result ok() {
        return new Result(Kind.OK, 0, List.of(), List.of());
    }

    public static Result inserted(int n) {
        return new Result(Kind.INSERTED, n, List.of(), List.of());
    }

    public static Result updated(int n) {
        return new Result(Kind.UPDATED, n, List.of(), List.of());
    }

    public static Result deleted(int n) {
        return new Result(Kind.DELETED, n, List.of(), List.of());
    }

    public static Result rows(List<String> columns, List<Object[]> rows) {
        Objects.requireNonNull(columns, "columns");
        Objects.requireNonNull(rows, "rows");
        List<Object[]> copy = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            copy.add(r.clone());
        }
        return new Result(Kind.ROWS, copy.size(), List.copyOf(columns), copy);
    }

    public Kind kind() {
        return kind;
    }

    public int count() {
        return count;
    }

    public List<String> columns() {
        return columns;
    }

    public List<Object[]> rows() {
        List<Object[]> copy = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            copy.add(r.clone());
        }
        return copy;
    }

    public String render() {
        return switch (kind) {
            case OK -> "OK";
            case INSERTED -> plural(count, "inserted");
            case UPDATED -> plural(count, "updated");
            case DELETED -> plural(count, "deleted");
            case ROWS -> renderTable();
        };
    }

    private static String plural(int n, String verb) {
        return n + (n == 1 ? " row " : " rows ") + verb;
    }

    /** Tekst jedne ćelije: NULL, TRUE/FALSE, inače toString(). */
    public static String cellText(Object v) {
        if (v == null) {
            return "NULL";
        }
        if (v instanceof Boolean b) {
            return b ? "TRUE" : "FALSE";
        }
        return v.toString();
    }

    private String renderTable() {
        int n = columns.size();
        int[] width = new int[n];
        for (int i = 0; i < n; i++) {
            width[i] = columns.get(i).length();
        }
        List<String[]> cells = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            String[] c = new String[n];
            for (int i = 0; i < n; i++) {
                c[i] = cellText(r[i]);
                width[i] = Math.max(width[i], c[i].length());
            }
            cells.add(c);
        }
        List<String> lines = new ArrayList<>();
        lines.add(line(columns.toArray(new String[0]), width));
        StringBuilder sep = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                sep.append("-+-");
            }
            sep.append("-".repeat(width[i]));
        }
        lines.add(sep.toString());
        for (String[] c : cells) {
            lines.add(line(c, width));
        }
        lines.add(rows.size() == 1 ? "(1 row)" : "(" + rows.size() + " rows)");
        return String.join("\n", lines);
    }

    private static String line(String[] cells, int[] width) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(" | ");
            }
            sb.append(cells[i]);
            sb.append(" ".repeat(width[i] - cells[i].length()));
        }
        return sb.toString().stripTrailing();
    }
}
