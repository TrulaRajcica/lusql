package com.algebra.lusql.analyzer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.ColumnRef;
import com.algebra.lusql.parser.Parser;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JoinBindingTest {

    private static final TableSchema USERS = new TableSchema("users", List.of(
            new Column("id", Type.INTEGER, true),
            new Column("name", Type.TEXT, true),
            new Column("age", Type.INTEGER, true),
            new Column("city_id", Type.INTEGER, true)));

    private static final TableSchema CITIES = new TableSchema("cities", List.of(
            new Column("id", Type.INTEGER, true),
            new Column("name", Type.TEXT, true)));

    private static final TableSchema ORDERS = new TableSchema("orders", List.of(
            new Column("id", Type.INTEGER, true),
            new Column("user_id", Type.INTEGER, true),
            new Column("total", Type.INTEGER, true)));

    private Catalog catalog;
    private Analyzer analyzer;

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        catalog.create(USERS);
        catalog.create(CITIES);
        catalog.create(ORDERS);
        analyzer = new Analyzer(catalog);
    }

    /** (13) nakon svih analiza Catalog je nepromijenjen. */
    @AfterEach
    void catalogUnchanged() {
        assertEquals(List.of("users", "cities", "orders"), catalog.tableNames());
        assertEquals(USERS, catalog.get("users"));
        assertEquals(CITIES, catalog.get("cities"));
        assertEquals(ORDERS, catalog.get("orders"));
    }

    private BoundStatement analyze(String sql) {
        return analyzer.analyze(Parser.parse(sql));
    }

    private BoundSelect select(String sql) {
        return assertInstanceOf(BoundSelect.class, analyze(sql));
    }

    private void assertError(String sql, String message) {
        AnalysisException ex = assertThrows(AnalysisException.class, () -> analyze(sql));
        assertEquals(message, ex.getMessage(), sql);
    }

    private static BoundColumn col(int t, int c, Type type) {
        return new BoundColumn(t, c, type);
    }

    private static BoundComparison eq(BoundExpr l, BoundExpr r) {
        return new BoundComparison(BinaryOp.EQ, l, r);
    }

    // (1)
    @Test
    void twoTablesQualified() {
        BoundSelect b = select("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id");
        assertEquals("users", b.table());
        assertEquals(1, b.joins().size());
        assertEquals("cities", b.joins().get(0).table());
        assertEquals(eq(col(0, 3, Type.INTEGER), col(1, 4, Type.INTEGER)), b.joins().get(0).on());
        assertArrayEquals(new int[] {1, 5}, b.projection());
        assertEquals(List.of("name", "name"), b.columnNames());
        assertNull(b.where());
        assertEquals(List.of("users", "cities"), b.tables());
    }

    // (2)
    @Test
    void starOverAllSources() {
        BoundSelect b = select("SELECT * FROM users u JOIN cities c ON u.city_id = c.id");
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, b.projection());
        assertEquals(List.of("id", "name", "age", "city_id", "id", "name"), b.columnNames());
    }

    // (3)
    @Test
    void ambiguousColumnsRejected() {
        assertError("SELECT name FROM users JOIN cities ON city_id = cities.id", "ambiguous column: name");
        assertError("SELECT * FROM users u JOIN cities c ON id = c.id", "ambiguous column: id");
        assertError("SELECT u.id FROM users u JOIN cities c ON u.city_id = c.id WHERE id = 1",
                "ambiguous column: id");

        BoundSelect a = select("SELECT u.name FROM users u JOIN cities ON city_id = cities.id");
        assertArrayEquals(new int[] {1}, a.projection());
        assertEquals(eq(col(0, 3, Type.INTEGER), col(1, 4, Type.INTEGER)), a.joins().get(0).on());
        BoundSelect a2 = select("SELECT users.name FROM users JOIN cities ON city_id = cities.id");
        assertArrayEquals(new int[] {1}, a2.projection());
        BoundSelect b = select("SELECT * FROM users u JOIN cities c ON u.id = c.id");
        assertEquals(eq(col(0, 0, Type.INTEGER), col(1, 4, Type.INTEGER)), b.joins().get(0).on());
        BoundSelect c = select("SELECT u.id FROM users u JOIN cities c ON u.city_id = c.id WHERE u.id = 1");
        assertEquals(new BoundComparison(BinaryOp.EQ, col(0, 0, Type.INTEGER), new BoundLiteral(1L, Type.INTEGER)),
                c.where());
        BoundSelect d = select("SELECT u.id FROM users u JOIN cities c ON u.city_id = c.id WHERE c.id = 1");
        assertEquals(new BoundComparison(BinaryOp.EQ, col(1, 4, Type.INTEGER), new BoundLiteral(1L, Type.INTEGER)),
                d.where());
    }

    // (4)
    @Test
    void uniqueUnqualifiedNamesResolve() {
        BoundSelect b = select("SELECT age, total FROM users u JOIN orders o ON user_id = u.id");
        assertArrayEquals(new int[] {2, 6}, b.projection());
        assertEquals(List.of("age", "total"), b.columnNames());
        assertEquals(eq(col(1, 5, Type.INTEGER), col(0, 0, Type.INTEGER)), b.joins().get(0).on());
    }

    // (5)
    @Test
    void threeTables() {
        BoundSelect b = select("SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
                + "JOIN orders o ON o.user_id = u.id");
        assertArrayEquals(new int[] {1, 5, 8}, b.projection());
        assertEquals(2, b.joins().size());
        assertEquals(eq(col(0, 3, Type.INTEGER), col(1, 4, Type.INTEGER)), b.joins().get(0).on());
        assertEquals(eq(col(2, 7, Type.INTEGER), col(0, 0, Type.INTEGER)), b.joins().get(1).on());
        assertEquals(List.of("users", "cities", "orders"), b.tables());
    }

    // (6)
    @Test
    void qualifiers() {
        BoundSelect b = select("SELECT users.name FROM users JOIN cities ON users.city_id = cities.id");
        assertArrayEquals(new int[] {1}, b.projection());
        assertEquals(eq(col(0, 3, Type.INTEGER), col(1, 4, Type.INTEGER)), b.joins().get(0).on());

        assertError("SELECT users.name FROM users u JOIN cities c ON u.city_id = c.id",
                "no such table or alias: users");
        assertError("SELECT x.name FROM users u JOIN cities c ON u.city_id = c.id", "no such table or alias: x");
        assertError("SELECT u.nope FROM users u JOIN cities c ON u.city_id = c.id", "no such column: u.nope");
        assertError("SELECT nope FROM users u JOIN cities c ON u.city_id = c.id", "no such column: nope");
    }

    // (7)
    @Test
    void aliases() {
        assertError("SELECT * FROM users JOIN users ON users.id = users.id", "duplicate table alias: users");
        assertError("SELECT * FROM users u JOIN cities u ON u.id = u.id", "duplicate table alias: u");

        BoundSelect b = select("SELECT a.name, b.name FROM users a JOIN users b ON a.city_id = b.city_id");
        assertArrayEquals(new int[] {1, 5}, b.projection());
        assertEquals("users", b.table());
        assertEquals("users", b.joins().get(0).table());
        assertEquals(eq(col(0, 3, Type.INTEGER), col(1, 7, Type.INTEGER)), b.joins().get(0).on());
        assertEquals(List.of("users", "users"), b.tables());
    }

    // (8)
    @Test
    void onSeesOnlyEarlierSourcesAndItself() {
        assertError("SELECT * FROM users u JOIN cities c ON o.user_id = u.id JOIN orders o ON o.id = c.id",
                "no such table or alias: o");
        assertError("SELECT * FROM users u JOIN cities c ON total = 1 JOIN orders o ON o.user_id = u.id",
                "no such column: total");

        String ok = "SELECT u.id FROM users u JOIN orders o ON name = 'Ada' AND o.user_id = u.id "
                + "JOIN cities c ON c.id = u.city_id";
        BoundSelect b = select(ok);
        BoundLogical on = assertInstanceOf(BoundLogical.class, b.joins().get(0).on());
        assertEquals(BinaryOp.AND, on.op());
        assertEquals(eq(col(0, 1, Type.TEXT), new BoundLiteral("Ada", Type.TEXT)), on.left());
        assertEquals(eq(col(1, 5, Type.INTEGER), col(0, 0, Type.INTEGER)), on.right());
        // cities je izvor 2 s offsetom 4 + 3 = 7
        assertEquals(eq(col(2, 7, Type.INTEGER), col(0, 3, Type.INTEGER)), b.joins().get(1).on());
        assertArrayEquals(new int[] {0}, b.projection());

        assertError(ok + " WHERE name = 'Ada'", "ambiguous column: name");
    }

    // (9)
    @Test
    void types() {
        assertError("SELECT * FROM users u JOIN cities c ON u.city_id",
                "type mismatch: expected BOOLEAN but got INTEGER");
        assertError("SELECT * FROM users u JOIN cities c ON u.name = c.id",
                "type mismatch: cannot compare TEXT with INTEGER");
        assertError("SELECT * FROM users u JOIN cities c ON u.city_id = c.id WHERE c.name > 1",
                "type mismatch: cannot compare TEXT with INTEGER");

        BoundSelect n = select("SELECT * FROM users u JOIN cities c ON NULL");
        assertEquals(BoundLiteral.NULL, n.joins().get(0).on());
        BoundSelect t = select("SELECT * FROM users u JOIN cities c ON TRUE");
        assertEquals(new BoundLiteral(Boolean.TRUE, Type.BOOLEAN), t.joins().get(0).on());
    }

    // (10)
    @Test
    void missingTablesBeforeColumns() {
        assertError("SELECT nope FROM users JOIN nope2 ON x = y", "no such table: nope2");
        assertError("SELECT * FROM nope u JOIN cities c ON u.a = c.id", "no such table: nope");
    }

    // (11)
    @Test
    void singleTable() {
        BoundSelect b = select("SELECT u.name FROM users u WHERE u.age > 30");
        assertArrayEquals(new int[] {1}, b.projection());
        assertTrue(b.joins().isEmpty());
        assertEquals(List.of("name"), b.columnNames());
        assertEquals(new BoundComparison(BinaryOp.GT, col(0, 2, Type.INTEGER), new BoundLiteral(30L, Type.INTEGER)),
                b.where());
        assertEquals(List.of("users"), b.tables());

        BoundSelect q = select("SELECT users.age FROM users");
        assertArrayEquals(new int[] {2}, q.projection());

        assertError("UPDATE users SET age = 1 WHERE users.id = 1",
                "qualified column references are not supported: users.id");
    }

    // (12)
    @Test
    void scopeDirectly() {
        Scope s = new Scope(List.of(USERS, CITIES), List.of("u", "c"));
        assertEquals(2, s.size());
        assertEquals(0, s.offset(0));
        assertEquals(4, s.offset(1));
        assertEquals(6, s.width());
        Scope p = s.prefix(1);
        assertEquals(4, p.width());
        assertEquals(1, p.size());
        assertEquals(col(1, 5, Type.TEXT), s.resolve(new ColumnRef("c", "name")));
        assertEquals(col(0, 3, Type.INTEGER), s.resolve(new ColumnRef(null, "city_id")));

        assertThrows(IllegalArgumentException.class, () -> new Scope(List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Scope(List.of(USERS), List.of("u", "c")));
        AnalysisException dup = assertThrows(AnalysisException.class,
                () -> new Scope(List.of(USERS, CITIES), List.of("x", "x")));
        assertEquals("duplicate table alias: x", dup.getMessage());
    }

    // (13)
    @Test
    void recordsValidate() {
        BoundSelect b = new BoundSelect("users", new int[] {0}, List.of("id"), null);
        assertTrue(b.joins().isEmpty());
        assertEquals(List.of("users"), b.tables());

        BoundExpr e = BoundLiteral.NULL;
        assertThrows(IllegalArgumentException.class, () -> new BoundJoin(" ", e));
        assertThrows(NullPointerException.class, () -> new BoundJoin("t", null));
    }
}
