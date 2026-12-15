package com.algebra.lusql.parser;

import static com.algebra.lusql.catalog.Type.BIGINT;
import static com.algebra.lusql.catalog.Type.BOOLEAN;
import static com.algebra.lusql.catalog.Type.INTEGER;
import static com.algebra.lusql.catalog.Type.TEXT;
import static com.algebra.lusql.parser.BinaryOp.AND;
import static com.algebra.lusql.parser.BinaryOp.EQ;
import static com.algebra.lusql.parser.BinaryOp.OR;
import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.catalog.IndexKind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AstTest {
    private static final ColumnRef A = new ColumnRef(null, "a");
    private static final ColumnRef B = new ColumnRef(null, "b");
    private static final ColumnRef C = new ColumnRef(null, "c");

    @Test
    void printPrecedenceAndQualified() {
        assertEquals("(a OR (b AND c))", AstPrinter.print(new BinaryExpr(OR, A, new BinaryExpr(AND, B, C))));
        assertEquals("u.name", AstPrinter.print(new ColumnRef("u", "name")));
    }

    @Test
    void printLiteralsAndUnary() {
        assertEquals("1000", AstPrinter.print(new Literal(1000L, INTEGER)));
        assertEquals("5", AstPrinter.print(new Literal(5L, BIGINT)));
        assertEquals("'it''s'", AstPrinter.print(new Literal("it's", TEXT)));
        assertEquals("TRUE", AstPrinter.print(new Literal(true, BOOLEAN)));
        assertEquals("FALSE", AstPrinter.print(new Literal(false, BOOLEAN)));
        assertEquals("NULL", AstPrinter.print(Literal.NULL));
        assertEquals("(NOT a)", AstPrinter.print(new NotExpr(A)));
        assertEquals("(a IS NULL)", AstPrinter.print(new IsNullExpr(A, false)));
        assertEquals("(a IS NOT NULL)", AstPrinter.print(new IsNullExpr(A, true)));
    }

    @Test
    void literalValidation() {
        assertThrows(IllegalArgumentException.class, () -> new Literal(Integer.valueOf(1), INTEGER));
        assertThrows(IllegalArgumentException.class, () -> new Literal("1", INTEGER));
        assertThrows(IllegalArgumentException.class, () -> new Literal(null, TEXT));
        assertThrows(IllegalArgumentException.class, () -> new Literal(1L, null));
    }

    private static SelectStmt sel() {
        Expr w = new BinaryExpr(OR, new BinaryExpr(EQ, A, new Literal(1L, INTEGER)),
                new NotExpr(new IsNullExpr(B, true)));
        return new SelectStmt(false, List.of(new ColumnRef(null, "a")), "t", w);
    }

    @Test
    void equalsAndHash() {
        Literal x = new Literal(Long.valueOf(1000L), INTEGER);
        Literal y = new Literal(Long.parseLong("1000"), INTEGER);
        assertEquals(x, y);
        assertEquals(x.hashCode(), y.hashCode());
        assertEquals(sel(), sel());
        assertEquals(sel().hashCode(), sel().hashCode());
    }

    @Test
    void immutability() {
        List<ColumnDef> cols = new ArrayList<>(List.of(new ColumnDef("a", INTEGER, true)));
        CreateTableStmt ct = new CreateTableStmt("t", cols);
        cols.add(new ColumnDef("b", TEXT, true));
        assertEquals(1, ct.columns().size());
        assertThrows(UnsupportedOperationException.class,
                () -> ct.columns().add(new ColumnDef("c", TEXT, true)));

        List<Literal> row = new ArrayList<>(List.of(new Literal(1L, INTEGER)));
        List<List<Literal>> rows = new ArrayList<>();
        rows.add(row);
        InsertStmt ins = new InsertStmt("t", List.of(), rows);
        row.add(Literal.NULL);
        rows.add(new ArrayList<>(List.of(Literal.NULL)));
        assertEquals(1, ins.rows().size());
        assertEquals(1, ins.rows().get(0).size());
        assertThrows(UnsupportedOperationException.class, () -> ins.rows().get(0).add(Literal.NULL));
        assertThrows(UnsupportedOperationException.class, () -> ins.rows().add(List.of(Literal.NULL)));
    }

    @Test
    void validations() {
        assertThrows(IllegalArgumentException.class, () -> new CreateTableStmt("t", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new InsertStmt("t", List.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new InsertStmt("t", List.of(), List.of(List.of(Literal.NULL), List.of())));
        assertThrows(IllegalArgumentException.class, () -> new UpdateStmt("t", List.of(), null));
        assertThrows(IllegalArgumentException.class, () -> new SelectStmt(true, List.of(A), "t", null));
        assertThrows(IllegalArgumentException.class, () -> new SelectStmt(false, List.of(), "t", null));
        assertThrows(IllegalArgumentException.class, () -> new SelectStmt(true, List.of(), " ", null));
        assertThrows(IllegalArgumentException.class, () -> new DropTableStmt("", false));
        assertThrows(IllegalArgumentException.class, () -> new DeleteStmt(" ", null));
        assertThrows(IllegalArgumentException.class, () -> new ColumnRef(null, " "));
        assertThrows(IllegalArgumentException.class, () -> new ColumnRef(" ", "a"));
        assertThrows(NullPointerException.class,
                () -> new CreateTableStmt("t", Arrays.asList(new ColumnDef("a", INTEGER, true), null)));
        assertThrows(NullPointerException.class,
                () -> new SelectStmt(false, Arrays.asList(A, null), "t", null));
        assertThrows(NullPointerException.class, () -> new NotExpr(null));
        assertThrows(NullPointerException.class, () -> new BinaryExpr(OR, A, null));
    }

    private static String kind(Statement s) {
        return switch (s) {
            case CreateTableStmt c -> "create";
            case DropTableStmt d -> "drop";
            case AlterTableAddColumnStmt a -> "alter";
            case InsertStmt i -> "insert";
            case UpdateStmt u -> "update";
            case DeleteStmt d -> "delete";
            case SelectStmt q -> "select";
            case CreateIndexStmt c -> "createIndex";
        };
    }

    @Test
    void exhaustiveSwitchAndSealed() {
        ColumnDef cd = new ColumnDef("a", INTEGER, false);
        assertEquals("create", kind(new CreateTableStmt("t", List.of(cd))));
        assertEquals("drop", kind(new DropTableStmt("t", true)));
        assertEquals("alter", kind(new AlterTableAddColumnStmt("t", cd)));
        assertEquals("insert", kind(new InsertStmt("t", List.of(), List.of(List.of(Literal.NULL)))));
        assertEquals("update",
                kind(new UpdateStmt("t", List.of(new Assignment("a", Literal.NULL)), null)));
        assertEquals("delete", kind(new DeleteStmt("t", null)));
        assertEquals("select", kind(new SelectStmt(true, List.of(), "t", null)));
        assertEquals("createIndex", kind(new CreateIndexStmt("i", "t", "a", IndexKind.HASH)));
        assertTrue(Statement.class.isSealed());
        assertEquals(8, Statement.class.getPermittedSubclasses().length);
        assertEquals(5, Expr.class.getPermittedSubclasses().length);
    }

    @Test
    void binaryOp() {
        assertEquals("OR", OR.symbol());
        assertEquals("AND", AND.symbol());
        assertEquals("=", EQ.symbol());
        assertEquals("<>", BinaryOp.NE.symbol());
        assertEquals("<", BinaryOp.LT.symbol());
        assertEquals("<=", BinaryOp.LE.symbol());
        assertEquals(">", BinaryOp.GT.symbol());
        assertEquals(">=", BinaryOp.GE.symbol());
        assertFalse(OR.isComparison());
        assertFalse(AND.isComparison());
        for (BinaryOp op : new BinaryOp[] {EQ, BinaryOp.NE, BinaryOp.LT, BinaryOp.LE, BinaryOp.GT, BinaryOp.GE}) {
            assertTrue(op.isComparison());
        }
    }
}
