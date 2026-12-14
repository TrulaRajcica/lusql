package com.algebra.lusql.analyzer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.ColumnRef;
import com.algebra.lusql.parser.Parser;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BoundExprBinderTest {

    private static final TableSchema T = new TableSchema("t", List.of(
            new Column("id", Type.INTEGER, true),
            new Column("name", Type.TEXT, true),
            new Column("age", Type.INTEGER, true),
            new Column("big", Type.BIGINT, true),
            new Column("active", Type.BOOLEAN, true)));

    private static BoundExpr bind(String sql) {
        return ExpressionBinder.bind(Parser.parseExpression(sql), T);
    }

    private static BoundExpr bindPredicate(String sql) {
        return ExpressionBinder.bindPredicate(Parser.parseExpression(sql), T);
    }

    private static void assertError(String sql, String message) {
        AnalysisException ex = assertThrows(AnalysisException.class, () -> bind(sql));
        assertEquals(message, ex.getMessage());
    }

    // (1) oblik vezanog izraza

    @Test
    void columnBindsToPositionAndType() {
        assertEquals(new BoundColumn(0, 2, Type.INTEGER), bind("age"));
    }

    @Test
    void comparisonBindsBothSides() {
        BoundExpr e = bind("age > 30");
        assertEquals(new BoundComparison(BinaryOp.GT,
                new BoundColumn(0, 2, Type.INTEGER),
                new BoundLiteral(30L, Type.INTEGER)), e);
        assertEquals(Type.BOOLEAN, e.type());
    }

    // (2) dopušteni izrazi

    @ParameterizedTest
    @ValueSource(strings = {
        "big = 1000", "age = big", "age = NULL", "NULL = NULL", "name < 'x'",
        "active = TRUE", "age IS NULL", "NOT active", "active AND age > 1"
    })
    void allowed(String sql) {
        assertNotNull(assertDoesNotThrow(() -> bind(sql)));
    }

    // (3) greške s točnom porukom

    @Test
    void unknownColumn() {
        assertError("nope = 1", "no such column: nope");
    }

    @Test
    void columnLookupIsCaseSensitive() {
        assertError("AGE = 1", "no such column: AGE");
    }

    @Test
    void comparisonTypeMismatchLeftThenRight() {
        assertError("age > 'hi'", "type mismatch: cannot compare INTEGER with TEXT");
        assertError("'hi' < age", "type mismatch: cannot compare TEXT with INTEGER");
        assertError("active = 1", "type mismatch: cannot compare BOOLEAN with INTEGER");
    }

    @Test
    void logicalOperandMustBeBoolean() {
        assertError("age AND active", "type mismatch: expected BOOLEAN but got INTEGER");
        assertError("NOT name", "type mismatch: expected BOOLEAN but got TEXT");
    }

    @Test
    void leftErrorWins() {
        assertError("nope = 1 AND age > 'x'", "no such column: nope");
    }

    @Test
    void predicateMustBeBoolean() {
        AnalysisException ex = assertThrows(AnalysisException.class, () -> bindPredicate("age"));
        assertEquals("type mismatch: expected BOOLEAN but got INTEGER", ex.getMessage());
        assertEquals(new BoundColumn(0, 4, Type.BOOLEAN), bindPredicate("active"));
        assertNull(ExpressionBinder.bindPredicate(null, T));
    }

    @Test
    void qualifiedColumnRejected() {
        AnalysisException ex = assertThrows(AnalysisException.class,
                () -> ExpressionBinder.bind(new ColumnRef("u", "id"), T));
        assertEquals("qualified column references are not supported: u.id", ex.getMessage());
    }

    // invarijanti zapisa

    @Test
    void recordInvariants() {
        assertNull(BoundLiteral.NULL.type());
        assertThrows(IllegalArgumentException.class, () -> new BoundLiteral(1L, null));
        assertThrows(IllegalArgumentException.class, () -> new BoundLiteral(null, Type.TEXT));
        assertThrows(IllegalArgumentException.class, () -> new BoundLiteral("x", Type.INTEGER));
        BoundExpr c = new BoundColumn(0, 0, Type.INTEGER);
        assertThrows(IllegalArgumentException.class, () -> new BoundComparison(BinaryOp.AND, c, c));
        assertThrows(IllegalArgumentException.class, () -> new BoundLogical(BinaryOp.EQ, c, c));
        assertEquals(Type.BOOLEAN, new BoundNot(BoundLiteral.NULL).type());
        assertEquals(Type.BOOLEAN, new BoundIsNull(c, true).type());
    }
}
