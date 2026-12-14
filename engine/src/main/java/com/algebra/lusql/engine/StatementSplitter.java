package com.algebra.lusql.engine;

import java.util.ArrayList;
import java.util.List;

/** Dijeli skriptu na naredbe po ';' izvan stringova i komentara. */
public final class StatementSplitter {

    private enum State { NORMAL, STRING, COMMENT }

    private StatementSplitter() {
    }

    public static List<String> split(String script) {
        List<String> out = new ArrayList<>();
        StringBuilder piece = new StringBuilder();
        boolean significant = false;
        State state = State.NORMAL;
        int n = script.length();
        for (int i = 0; i < n; i++) {
            char c = script.charAt(i);
            switch (state) {
                case NORMAL -> {
                    if (c == ';') {
                        if (significant) {
                            out.add(piece.toString().strip());
                        }
                        piece.setLength(0);
                        significant = false;
                        continue;
                    }
                    if (c == '\'') {
                        state = State.STRING;
                        significant = true;
                    } else if (c == '-' && i + 1 < n && script.charAt(i + 1) == '-') {
                        state = State.COMMENT;
                    } else if (!Character.isWhitespace(c)) {
                        significant = true;
                    }
                    piece.append(c);
                }
                case STRING -> {
                    if (c == '\'') {
                        state = State.NORMAL;
                    }
                    piece.append(c);
                }
                case COMMENT -> {
                    if (c == '\n') {
                        state = State.NORMAL;
                    }
                    piece.append(c);
                }
            }
        }
        if (significant) {
            out.add(piece.toString().strip());
        }
        return List.copyOf(out);
    }

    public static boolean isComplete(String text) {
        State state = State.NORMAL;
        char last = 0;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            switch (state) {
                case NORMAL -> {
                    if (c == '\'') {
                        state = State.STRING;
                        last = c;
                    } else if (c == '-' && i + 1 < n && text.charAt(i + 1) == '-') {
                        state = State.COMMENT;
                    } else if (!Character.isWhitespace(c)) {
                        last = c;
                    }
                }
                case STRING -> {
                    if (c == '\'') {
                        state = State.NORMAL;
                    }
                    last = '\'';
                }
                case COMMENT -> {
                    if (c == '\n') {
                        state = State.NORMAL;
                    }
                }
            }
        }
        return last == ';';
    }
}
