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
import com.algebra.lusql.parser.BinaryOp;
import java.util.ArrayList;
import java.util.List;

/**
 * Evaluator vezanih izraza nad redom. Logički rezultat je Boolean ili null (null = UNKNOWN).
 * Sva usporedba vrijednosti ide kroz {@link Values}; red prolazi filtar samo na točno TRUE.
 *
 * <p>Lijeva kralježnica BoundLogical/BoundComparison čvorova obrađuje se petljom (fold odozdo
 * prema gore, svaki čvor svojim operatorom), pa lijevo-duboki lanci AND/OR ne troše stog. U
 * desno dijete i u operand NOT/IS NULL ulazi se rekurzivno; ta dubina je ograničena parserom.
 * Redoslijed izračunavanja je isti kao kod rekurzivne verzije: lijevo potpuno, pa desno.
 */
public final class Evaluator {

    private Evaluator() {
    }

    public static Object eval(BoundExpr e, Object[] row) {
        if (!isBinary(e)) {
            return evalLeaf(e, row);
        }
        List<BoundExpr> spine = new ArrayList<>();
        BoundExpr cur = e;
        while (isBinary(cur)) {
            spine.add(cur);
            cur = leftOf(cur);
        }
        Object acc = evalLeaf(cur, row);
        for (int i = spine.size() - 1; i >= 0; i--) {
            BoundExpr node = spine.get(i);
            if (node instanceof BoundComparison c) {
                acc = compare(c.op(), acc, eval(c.right(), row));
            } else {
                BoundLogical l = (BoundLogical) node;
                Bool3 left = Values.toBool3(acc);
                Bool3 right = Values.toBool3(eval(l.right(), row));
                acc = logical(l.op(), left, right);
            }
        }
        return acc;
    }

    public static Bool3 test(BoundExpr e, Object[] row) {
        return Values.toBool3(eval(e, row));
    }

    public static boolean matches(BoundExpr predicate, Object[] row) {
        return predicate == null || test(predicate, row).isTrue();
    }

    private static boolean isBinary(BoundExpr e) {
        return e instanceof BoundComparison || e instanceof BoundLogical;
    }

    private static BoundExpr leftOf(BoundExpr e) {
        return e instanceof BoundComparison c ? c.left() : ((BoundLogical) e).left();
    }

    /** Čvor koji nije BoundComparison/BoundLogical. */
    private static Object evalLeaf(BoundExpr e, Object[] row) {
        return switch (e) {
            case BoundColumn c -> row[c.columnIndex()];
            case BoundLiteral l -> l.value();
            case BoundComparison c -> eval(c, row);
            case BoundLogical l -> eval(l, row);
            case BoundNot n -> Values.toBool3(eval(n.operand(), row)).not().toBoolean();
            case BoundIsNull i -> Boolean.valueOf((eval(i.operand(), row) == null) != i.negated());
        };
    }

    private static Boolean compare(BinaryOp op, Object l, Object r) {
        Bool3 res = switch (op) {
            case EQ -> Values.eq(l, r);
            case NE -> Values.ne(l, r);
            case LT -> Values.lt(l, r);
            case LE -> Values.le(l, r);
            case GT -> Values.gt(l, r);
            case GE -> Values.ge(l, r);
            case AND, OR -> throw new IllegalStateException("not a comparison: " + op);
        };
        return res.toBoolean();
    }

    private static Boolean logical(BinaryOp op, Bool3 left, Bool3 right) {
        Bool3 res = switch (op) {
            case AND -> left.and(right);
            case OR -> left.or(right);
            case EQ, NE, LT, LE, GT, GE -> throw new IllegalStateException("not a logical operator: " + op);
        };
        return res.toBoolean();
    }
}
