package com.algebra.lusql.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.analyzer.BoundColumn;
import com.algebra.lusql.analyzer.BoundComparison;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.parser.BinaryOp;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExecutorJoinTest {

    private static final class Counting implements Operator {
        final Operator d;
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger nexts = new AtomicInteger();

        Counting(Operator d) {
            this.d = d;
        }

        public void open() {
            opens.incrementAndGet();
            d.open();
        }

        public Object[] next() {
            nexts.incrementAndGet();
            return d.next();
        }

        public void close() {
            d.close();
        }
    }

    private Catalog catalog;
    private InMemoryStorage storage;
    private Analyzer analyzer;
    private Executor executor;

    private Result run(String sql) {
        return executor.execute(analyzer.analyze(Parser.parse(sql)));
    }

    @BeforeEach
    void setUp() {
        catalog = new Catalog();
        storage = new InMemoryStorage(catalog);
        analyzer = new Analyzer(catalog);
        executor = new Executor(catalog, storage);
        run("CREATE TABLE users(id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        run("CREATE TABLE cities(id INTEGER, name TEXT)");
        run("CREATE TABLE orders(id INTEGER, user_id INTEGER, total INTEGER)");
        run("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
        run("INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')");
        run("INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)");
    }

    private static List<String> multiset(Result r) {
        List<String> l = new ArrayList<>();
        for (Object[] row : r.rows()) {
            l.add(Arrays.asList(row).toString());
        }
        Collections.sort(l);
        return l;
    }

    private static List<String> expected(String... rows) {
        List<String> l = new ArrayList<>(Arrays.asList(rows));
        Collections.sort(l);
        return l;
    }

    private static final String J1 = "SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id";

    @Test
    void case1_basicJoin() {
        Result r = run(J1);
        assertEquals(List.of("name", "name"), r.columns());
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split]"), multiset(r));
    }

    @Test
    void case2_where() {
        assertEquals(expected("[Ada, Zagreb]", "[Cy, Split]"), multiset(run(J1 + " WHERE u.age > 20")));
    }

    @Test
    void case3_star() {
        Result r = run("SELECT * FROM users u JOIN cities c ON u.city_id = c.id");
        assertEquals(List.of("id", "name", "age", "city_id", "id", "name"), r.columns());
        assertEquals(3, r.rows().size());
        List<String> m = multiset(r);
        assertTrue(m.contains("[1, Ada, 30, 10, 10, Zagreb]"));
        assertTrue(m.contains("[2, Ben, null, 10, 10, Zagreb]"));
        boolean found = false;
        for (Object[] row : r.rows()) {
            if (Arrays.equals(row, new Object[] {1L, "Ada", 30L, 10L, 10L, "Zagreb"})) {
                found = true;
            }
        }
        assertTrue(found);
    }

    @Test
    void case4_multiplyAndLargeId() {
        Result r = run("SELECT u.name, o.total FROM users u JOIN orders o ON o.user_id = u.id");
        assertEquals(expected("[Ada, 50]", "[Ada, 20]", "[Cy, 99]", "[Zoe, 5]"), multiset(r));
    }

    @Test
    void case5_emptyResult() {
        Result r = run("SELECT * FROM cities c JOIN orders o ON c.id = o.id");
        assertEquals(0, r.rows().size());
        assertEquals(List.of("id", "name", "id", "user_id", "total"), r.columns());
        assertTrue(r.render().endsWith("(0 rows)"));
    }

    @Test
    void case6_nullSemantics() {
        Result r = run("SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id <> c.id");
        assertEquals(expected("[Ada, Split]", "[Ada, Rijeka]", "[Ben, Split]", "[Ben, Rijeka]",
                "[Cy, Zagreb]", "[Cy, Rijeka]"), multiset(r));
        Result r2 = run(J1.replace("u.city_id = c.id", "u.city_id = c.id OR u.city_id IS NULL"));
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]", "[Cy, Split]",
                "[Zoe, Zagreb]", "[Zoe, Split]", "[Zoe, Rijeka]"), multiset(r2));
    }

    @Test
    void case7_selfJoin() {
        Result r = run("SELECT a.name, b.name FROM users a JOIN users b ON a.city_id = b.city_id");
        assertEquals(expected("[Ada, Ada]", "[Ada, Ben]", "[Ben, Ada]", "[Ben, Ben]", "[Cy, Cy]"), multiset(r));
    }

    @Test
    void case8_threeTables() {
        Result r = run("SELECT u.name, c.name, o.total FROM users u JOIN cities c ON u.city_id = c.id "
                + "JOIN orders o ON o.user_id = u.id");
        assertEquals(expected("[Ada, Zagreb, 50]", "[Ada, Zagreb, 20]", "[Cy, Split, 99]"), multiset(r));
    }

    @Test
    void case9_ambiguous() {
        AnalysisException ex = assertThrows(AnalysisException.class,
                () -> run("SELECT name FROM users JOIN cities ON city_id = cities.id"));
        assertEquals("ambiguous column: name", ex.getMessage());
    }

    @Test
    void case10_afterDelete() {
        run("DELETE FROM cities WHERE id = 20");
        assertEquals(expected("[Ada, Zagreb]", "[Ben, Zagreb]"), multiset(run(J1)));
    }

    private static int drain(Operator op) {
        int n = 0;
        Object[] row;
        while ((row = op.next()) != null) {
            assertEquals(6, row.length);
            n++;
        }
        return n;
    }

    @Test
    void case11_operator() {
        NestedLoopJoin j = new NestedLoopJoin(new SeqScan(storage, "users"), new SeqScan(storage, "cities"), null);
        assertThrows(IllegalStateException.class, j::next);
        j.open();
        assertEquals(12, drain(j));
        j.close();
        assertThrows(IllegalStateException.class, j::next);
        j.open();
        assertEquals(12, drain(j));
        j.close();
    }

    @Test
    void case11_rightReopenedPerLeftRow() {
        Counting right = new Counting(new SeqScan(storage, "cities"));
        NestedLoopJoin j = new NestedLoopJoin(new SeqScan(storage, "users"), right, null);
        j.open();
        assertEquals(12, drain(j));
        j.close();
        assertEquals(4, right.opens.get());
    }

    @Test
    void case11_emptySides() {
        run("CREATE TABLE empty_t(id INTEGER)");
        NestedLoopJoin a = new NestedLoopJoin(new SeqScan(storage, "empty_t"), new SeqScan(storage, "cities"), null);
        a.open();
        assertNull(a.next());
        a.close();
        NestedLoopJoin b = new NestedLoopJoin(new SeqScan(storage, "users"), new SeqScan(storage, "empty_t"), null);
        b.open();
        assertNull(b.next());
        b.close();
    }

    @Test
    void case11_streaming() {
        Counting left = new Counting(new SeqScan(storage, "users"));
        BoundComparison on = new BoundComparison(BinaryOp.EQ,
                new BoundColumn(0, 3, Type.INTEGER), new BoundColumn(1, 4, Type.INTEGER));
        NestedLoopJoin j = new NestedLoopJoin(left, new SeqScan(storage, "cities"), on);
        j.open();
        assertTrue(j.next() != null);
        assertEquals(1, left.nexts.get());
        j.close();
    }
}
