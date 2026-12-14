package com.algebra.lusql.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.BoundExpr;
import com.algebra.lusql.analyzer.BoundLiteral;
import com.algebra.lusql.analyzer.ExpressionBinder;
import com.algebra.lusql.catalog.Bool3;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.Parser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoundExprEvaluatorTest {

    private static final TableSchema USERS = new TableSchema("users", List.of(
            new Column("id", Type.INTEGER, false),
            new Column("name", Type.TEXT, true),
            new Column("age", Type.INTEGER, true),
            new Column("city_id", Type.INTEGER, true)));

    /** Novi Long objekti (ne iz cachea), da bi se uhvatila usporedba s ==. */
    private static Long n(String s) {
        return Long.valueOf(Long.parseLong(s));
    }

    private static final Object[] ADA = {n("1"), "Ada", n("30"), n("10")};
    private static final Object[] BEN = {n("2"), "Ben", null, n("10")};
    private static final Object[] CY = {n("3"), "Cy", n("40"), n("20")};
    private static final Object[] ZOE = {n("1000"), "Zoe", n("30"), null};
    private static final List<Object[]> ROWS = List.of(ADA, BEN, CY, ZOE);

    private static BoundExpr pred(String where) {
        return ExpressionBinder.bindPredicate(Parser.parseExpression(where), USERS);
    }

    private static List<Long> ids(String where) {
        BoundExpr p = pred(where);
        List<Long> out = new ArrayList<>();
        for (Object[] row : ROWS) {
            if (Evaluator.matches(p, row)) {
                out.add((Long) row[0]);
            }
        }
        return out;
    }

    private static List<Long> l(long... xs) {
        List<Long> out = new ArrayList<>();
        for (long x : xs) {
            out.add(x);
        }
        return out;
    }

    @Test
    void comparisons() {
        assertEquals(l(1, 1000), ids("age = 30"));
        assertEquals(l(3), ids("age <> 30"));
        assertEquals(l(3), ids("age > 30"));
        assertEquals(l(3), ids("NOT age = 30"));
        assertEquals(l(1000), ids("id = 1000"));
        assertEquals(l(1, 1000), ids("name = 'Ada' OR name = 'Zoe'"));
        assertEquals(l(1), ids("name < 'B'"));
        assertEquals(l(1, 1000), ids("age >= 30 AND age <= 30"));
    }

    @Test
    void isNull() {
        assertEquals(l(2), ids("age IS NULL"));
        assertEquals(l(1, 3, 1000), ids("age IS NOT NULL"));
        assertEquals(l(1, 2, 3, 1000), ids("age = NULL IS NULL"));
        assertEquals(l(1), ids("city_id = 10 AND NOT age IS NULL"));
    }

    @Test
    void threeValuedLogic() {
        assertEquals(l(1), ids("age > 20 AND city_id = 10"));
        assertEquals(l(1, 2, 1000), ids("age = 30 OR city_id = 10"));
        assertEquals(l(), ids("age > 100 OR city_id = 99"));
        assertEquals(l(), ids("age = NULL"));
        assertEquals(l(), ids("NOT (age = NULL)"));
    }

    @Test
    void directApi() {
        assertEquals(Bool3.UNKNOWN, Evaluator.test(pred("age > 30"), BEN));
        assertNull(Evaluator.eval(BoundLiteral.NULL, ADA));
        assertTrue(Evaluator.matches(null, ADA));
    }
}
