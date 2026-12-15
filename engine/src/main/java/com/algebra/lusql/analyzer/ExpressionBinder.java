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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Veže AST izraz na shemu jedne tablice ili na Scope više izvora: stupci se razrješavaju na
 * poziciju, a tipovi se provjeravaju statički. Lijevi operand se veže i provjerava potpuno prije
 * desnog; prva greška pobjeđuje. Ne mijenja Catalog ni shemu.
 */
public final class ExpressionBinder {

    private ExpressionBinder() {
    }

    public static BoundExpr bind(Expr expr, TableSchema schema) {
        Objects.requireNonNull(expr, "expr");
        Objects.requireNonNull(schema, "schema");
        return bindWith(expr, c -> bindColumn(c, schema));
    }

    /** null -> null (nema WHERE); inače vezani izraz čiji je tip BOOLEAN ili null. */
    public static BoundExpr bindPredicate(Expr expr, TableSchema schema) {
        if (expr == null) {
            return null;
        }
        return requireBoolean(bind(expr, schema));
    }

    /** Kao bind(Expr, TableSchema), ali stupci se razrješavaju kroz Scope (kvalificirana imena dopuštena). */
    public static BoundExpr bind(Expr expr, Scope scope) {
        Objects.requireNonNull(expr, "expr");
        Objects.requireNonNull(scope, "scope");
        return bindWith(expr, scope::resolve);
    }

    /** null -> null; inače vezani izraz nad Scopeom čiji je tip BOOLEAN ili null. */
    public static BoundExpr bindPredicate(Expr expr, Scope scope) {
        if (expr == null) {
            return null;
        }
        return requireBoolean(bind(expr, scope));
    }

    /**
     * Lijeva kralježnica binarnih čvorova veže se petljom: najprije najlijeviji list, zatim se
     * odozdo prema gore veže desno dijete svakog čvora (rekurzivno; ta dubina je ograničena
     * parserom) i kombinira. Redoslijed provjera je isti kao kod rekurzivnog vezanja: lijevi
     * operand je potpuno vezan i provjeren prije desnog.
     */
    private static BoundExpr bindWith(Expr expr, Function<ColumnRef, BoundExpr> columns) {
        List<BinaryExpr> spine = new ArrayList<>();
        Expr cur = expr;
        while (cur instanceof BinaryExpr b) {
            spine.add(b);
            cur = b.left();
        }
        BoundExpr acc = bindLeaf(cur, columns);
        for (int i = spine.size() - 1; i >= 0; i--) {
            acc = bindBinary(spine.get(i), acc, columns);
        }
        return acc;
    }

    /** Vezanje čvora koji nije BinaryExpr. */
    private static BoundExpr bindLeaf(Expr expr, Function<ColumnRef, BoundExpr> columns) {
        return switch (expr) {
            case ColumnRef c -> columns.apply(c);
            case Literal l -> l.type() == null ? BoundLiteral.NULL : new BoundLiteral(l.value(), l.type());
            case BinaryExpr b -> bindWith(b, columns);
            case NotExpr n -> new BoundNot(requireBoolean(bindWith(n.operand(), columns)));
            case IsNullExpr i -> new BoundIsNull(bindWith(i.operand(), columns), i.negated());
        };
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

    /** boundLeft je već vezani (i potpuno provjereni) lijevi operand čvora b. */
    private static BoundExpr bindBinary(BinaryExpr b, BoundExpr boundLeft,
            Function<ColumnRef, BoundExpr> columns) {
        if (b.op().isComparison()) {
            BoundExpr left = boundLeft;
            BoundExpr right = bindWith(b.right(), columns);
            Type lt = left.type();
            Type rt = right.type();
            if (lt != null && rt != null && !Values.compatible(lt, rt)) {
                throw new AnalysisException("type mismatch: cannot compare "
                        + lt.name() + " with " + rt.name());
            }
            return new BoundComparison(b.op(), left, right);
        }
        BoundExpr left = requireBoolean(boundLeft);
        BoundExpr right = requireBoolean(bindWith(b.right(), columns));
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
