package com.algebra.lusql.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * Kanonski ispis izraza s punim zagradama.
 *
 * <p>Lijeva kralježnica binarnih čvorova obrađuje se petljom (lijevo-duboki lanci AND/OR mogu
 * biti proizvoljno dugi); u desno dijete i u operand NOT/IS NULL ulazi se rekurzivno, jer je ta
 * dubina ograničena s {@link Parser#MAX_EXPRESSION_DEPTH}.
 */
public final class AstPrinter {
    private AstPrinter() {}

    public static String print(Expr e) {
        StringBuilder sb = new StringBuilder();
        print(e, sb);
        return sb.toString();
    }

    private static void print(Expr e, StringBuilder sb) {
        List<BinaryExpr> spine = new ArrayList<>();
        Expr cur = e;
        while (cur instanceof BinaryExpr b) {
            spine.add(b);
            cur = b.left();
        }
        for (int i = 0; i < spine.size(); i++) {
            sb.append('(');
        }
        printLeaf(cur, sb);
        for (int i = spine.size() - 1; i >= 0; i--) {
            BinaryExpr b = spine.get(i);
            sb.append(' ').append(b.op().symbol()).append(' ');
            print(b.right(), sb);
            sb.append(')');
        }
    }

    /** Ispis čvora koji nije BinaryExpr. */
    private static void printLeaf(Expr e, StringBuilder sb) {
        switch (e) {
            case ColumnRef c -> sb.append(c.table() != null ? c.table() + "." + c.name() : c.name());
            case Literal l -> sb.append(printLiteral(l));
            case BinaryExpr b -> print(b, sb);
            case NotExpr n -> {
                sb.append("(NOT ");
                print(n.operand(), sb);
                sb.append(')');
            }
            case IsNullExpr i -> {
                sb.append('(');
                print(i.operand(), sb);
                sb.append(i.negated() ? " IS NOT NULL)" : " IS NULL)");
            }
        }
    }

    private static String printLiteral(Literal l) {
        if (l.type() == null) {
            return "NULL";
        }
        return switch (l.type()) {
            case INTEGER, BIGINT -> l.value().toString();
            case TEXT -> "'" + ((String) l.value()).replace("'", "''") + "'";
            case BOOLEAN -> ((Boolean) l.value()) ? "TRUE" : "FALSE";
        };
    }
}
