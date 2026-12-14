package com.algebra.lusql.executor;

import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundIsNull;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.analyzer.BoundLogical;
import com.algebra.lusql.analyzer.BoundNot;
import com.algebra.lusql.catalog.Bool3;
import com.algebra.lusql.catalog.Values;

/**
 * Evaluator vezanih izraza nad redom. Logički rezultat je Boolean ili null (null = UNKNOWN).
 * Sva usporedba vrijednosti ide kroz {@link Values}; red prolazi filtar samo na točno TRUE.
 */
public final class Evaluator {

    private Evaluator() {
    }

    public static Object eval(BoundExpr e, Object[] row) {
        return switch (e) {
            case BoundColumn c -> row[c.columnIndex()];
            case BoundLiteral l -> l.value();
            case BoundComparison c -> compare(c, row);
            case BoundLogical l -> logical(l, row);
            case BoundNot n -> Values.toBool3(eval(n.operand(), row)).not().toBoolean();
            case BoundIsNull i -> Boolean.valueOf((eval(i.operand(), row) == null) != i.negated());
        };
    }

    public static Bool3 test(BoundExpr e, Object[] row) {
        return Values.toBool3(eval(e, row));
    }

    public static boolean matches(BoundExpr predicate, Object[] row) {
        return predicate == null || test(predicate, row).isTrue();
    }

    private static Boolean compare(BoundComparison c, Object[] row) {
        Object l = eval(c.left(), row);
        Object r = eval(c.right(), row);
        Bool3 res = switch (c.op()) {
            case EQ -> Values.eq(l, r);
            case NE -> Values.ne(l, r);
            case LT -> Values.lt(l, r);
            case LE -> Values.le(l, r);
            case GT -> Values.gt(l, r);
            case GE -> Values.ge(l, r);
            case AND, OR -> throw new IllegalStateException("not a comparison: " + c.op());
        };
        return res.toBoolean();
    }

    private static Boolean logical(BoundLogical l, Object[] row) {
        Bool3 left = Values.toBool3(eval(l.left(), row));
        Bool3 right = Values.toBool3(eval(l.right(), row));
        Bool3 res = switch (l.op()) {
            case AND -> left.and(right);
            case OR -> left.or(right);
            case EQ, NE, LT, LE, GT, GE -> throw new IllegalStateException("not a logical operator: " + l.op());
        };
        return res.toBoolean();
    }
}
