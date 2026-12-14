package com.algebra.lusql.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExecutorResultTest {

    @Test
    void simpleRenders() {
        assertEquals("OK", Result.ok().render());
        assertEquals("1 row inserted", Result.inserted(1).render());
        assertEquals("4 rows inserted", Result.inserted(4).render());
        assertEquals("0 rows updated", Result.updated(0).render());
        assertEquals("1 row updated", Result.updated(1).render());
        assertEquals("1 row deleted", Result.deleted(1).render());
        assertEquals("2 rows deleted", Result.deleted(2).render());
    }

    @Test
    void tableRenders() {
        assertEquals("name | age\n-----+----\nCy   | 40\n(1 row)",
                Result.rows(List.of("name", "age"), List.<Object[]>of(new Object[] {"Cy", 40L})).render());
        assertEquals("id   | name | active\n-----+------+-------\n1    | NULL | TRUE\n"
                        + "1000 | Zoe  | FALSE\n(2 rows)",
                Result.rows(List.of("id", "name", "active"),
                        List.<Object[]>of(new Object[] {1L, null, true},
                                new Object[] {1000L, "Zoe", false})).render());
        assertEquals("a\n-\n(0 rows)", Result.rows(List.of("a"), List.of()).render());
    }

    @Test
    void defensiveCopies() {
        Object[] row = {"Cy", 40L};
        List<Object[]> in = new ArrayList<>();
        in.add(row);
        Result r = Result.rows(List.of("name", "age"), in);
        String before = r.render();
        row[0] = "XXXXXXXX";
        in.clear();
        r.rows().get(0)[0] = "YYYYYYYY";
        r.rows().clear();
        assertEquals(before, r.render());
        assertEquals(1, r.count());
        assertEquals(Result.Kind.ROWS, r.kind());
        assertEquals(List.of("name", "age"), r.columns());
    }

    @Test
    void kindAndCount() {
        assertEquals(Result.Kind.OK, Result.ok().kind());
        assertEquals(0, Result.ok().count());
        assertEquals(Result.Kind.INSERTED, Result.inserted(3).kind());
        assertEquals(3, Result.inserted(3).count());
        assertEquals(Result.Kind.UPDATED, Result.updated(2).kind());
        assertEquals(2, Result.updated(2).count());
        assertEquals(Result.Kind.DELETED, Result.deleted(5).kind());
        assertEquals(5, Result.deleted(5).count());
        assertEquals(List.of(), Result.ok().columns());
        assertEquals(0, Result.ok().rows().size());
    }
}
