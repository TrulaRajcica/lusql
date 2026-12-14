package com.algebra.lusql.parser;

/** Kanonski ispis izraza s punim zagradama. */
public final class AstPrinter {
    private AstPrinter() {}

    public static String print(Expr e) {
        return switch (e) {
            case ColumnRef c -> c.table() != null ? c.table() + "." + c.name() : c.name();
            case Literal l -> printLiteral(l);
            case BinaryExpr b -> "(" + print(b.left()) + " " + b.op().symbol() + " " + print(b.right()) + ")";
            case NotExpr n -> "(NOT " + print(n.operand()) + ")";
            case IsNullExpr i -> "(" + print(i.operand()) + (i.negated() ? " IS NOT NULL)" : " IS NULL)");
        };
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
