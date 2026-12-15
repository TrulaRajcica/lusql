package com.algebra.lusql.planner;

import com.algebra.lusql.executor.Operator;
import java.util.ArrayList;
import java.util.List;

/** Ispis stabla plana: label() korijena, pa djeca rekurzivno s ASCII/Unicode granama. */
public final class PlanPrinter {

    private PlanPrinter() {
    }

    public static String render(Operator root) {
        List<String> lines = new ArrayList<>();
        lines.add(root.label());
        children(root, "", lines);
        return String.join("\n", lines);
    }

    private static void children(Operator op, String prefix, List<String> lines) {
        List<Operator> kids = op.children();
        for (int i = 0; i < kids.size(); i++) {
            boolean last = i == kids.size() - 1;
            Operator kid = kids.get(i);
            lines.add(prefix + (last ? "└─ " : "├─ ") + kid.label());
            children(kid, prefix + (last ? "   " : "│  "), lines);
        }
    }
}
