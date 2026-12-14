package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.catalog.Values;
import com.algebra.lusql.parser.BinaryExpr;
import com.algebra.lusql.parser.ColumnRef;
import com.algebra.lusql.parser.Expr;
import com.algebra.lusql.parser.IsNullExpr;
import com.algebra.lusql.parser.Literal;
import com.algebra.lusql.parser.NotExpr;
import java.util.Objects;

/**
 * Veže AST izraz na shemu jedne tablice: stupci se razrješavaju na poziciju, a tipovi se
 * provjeravaju statički. Lijevi operand se veže i provjerava potpuno prije desnog; prva
 * greška pobjeđuje. Ne mijenja Catalog ni shemu.
 */
public final class ExpressionBinder {

    private ExpressionBinder() {
    }

    public static BoundExpr bind(Expr expr, TableSchema schema) {
        Objects.requireNonNull(expr, "expr");
        Objects.requireNonNull(schema, "schema");
        return switch (expr) {
            case ColumnRef c -> bindColumn(c, schema);
            case Literal l -> l.type() == null ? BoundLiteral.NULL : new BoundLiteral(l.value(), l.type());
            case BinaryExpr b -> bindBinary(b, schema);
            case NotExpr n -> new BoundNot(requireBoolean(bind(n.operand(), schema)));
            case IsNullExpr i -> new BoundIsNull(bind(i.operand(), schema), i.negated());
        };
    }

    /** null -> null (nema WHERE); inače vezani izraz čiji je tip BOOLEAN ili null. */
    public static BoundExpr bindPredicate(Expr expr, TableSchema schema) {
        if (expr == null) {
            return null;
        }
        return requireBoolean(bind(expr, schema));
    }

    private static BoundExpr bindColumn(ColumnRef c, TableSchema schema) {
        if (c.table() != null) {
            throw new AnalysisException("qualified column references are not supported: "
                    + c.table() + "." + c.name());
        }
        if (!schema.hasColumn(c.name())) {
            throw new AnalysisException("no such column: " + c.name());
        }
        int idx = schema.indexOf(c.name());
        return new BoundColumn(0, idx, schema.columns().get(idx).type());
    }

    private static BoundExpr bindBinary(BinaryExpr b, TableSchema schema) {
        if (b.op().isComparison()) {
            BoundExpr left = bind(b.left(), schema);
            BoundExpr right = bind(b.right(), schema);
            Type lt = left.type();
            Type rt = right.type();
            if (lt != null && rt != null && !Values.compatible(lt, rt)) {
                throw new AnalysisException("type mismatch: cannot compare "
                        + lt.name() + " with " + rt.name());
            }
            return new BoundComparison(b.op(), left, right);
        }
        BoundExpr left = requireBoolean(bind(b.left(), schema));
        BoundExpr right = requireBoolean(bind(b.right(), schema));
        return new BoundLogical(b.op(), left, right);
    }

    private static BoundExpr requireBoolean(BoundExpr e) {
        Type t = e.type();
        if (t != null && t != Type.BOOLEAN) {
            throw new AnalysisException("type mismatch: expected BOOLEAN but got " + t.name());
        }
        return e;
    }
}
