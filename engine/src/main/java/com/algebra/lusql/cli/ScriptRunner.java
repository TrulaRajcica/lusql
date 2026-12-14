package com.algebra.lusql.cli;

public final class ScriptRunner {
    private ScriptRunner() {
    }

    public static String runScript(String script) {
        StringBuilder sb = new StringBuilder();
        for (String line : script.split("\\R")) {
            String s = line.strip();
            if (!s.isEmpty()) {
                sb.append(s).append("\n");
            }
        }
        return sb.toString();
    }
}
