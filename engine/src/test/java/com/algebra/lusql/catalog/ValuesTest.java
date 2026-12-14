package com.algebra.lusql.catalog;

import static com.algebra.lusql.catalog.Bool3.FALSE;
import static com.algebra.lusql.catalog.Bool3.TRUE;
import static com.algebra.lusql.catalog.Bool3.UNKNOWN;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class ValuesTest {

    // (1) Bool3

    @Test
    void bool3Not() {
        assertEquals(FALSE, TRUE.not());
        assertEquals(TRUE, FALSE.not());
        assertEquals(UNKNOWN, UNKNOWN.not());
    }

    @Test
    void bool3AndKleene() {
        assertEquals(TRUE, TRUE.and(TRUE));
        assertEquals(FALSE, TRUE.and(FALSE));
        assertEquals(UNKNOWN, TRUE.and(UNKNOWN));
        assertEquals(FALSE, FALSE.and(TRUE));
        assertEquals(FALSE, FALSE.and(FALSE));
        assertEquals(FALSE, FALSE.and(UNKNOWN));
        assertEquals(UNKNOWN, UNKNOWN.and(TRUE));
        assertEquals(FALSE, UNKNOWN.and(FALSE));
        assertEquals(UNKNOWN, UNKNOWN.and(UNKNOWN));
    }

    @Test
    void bool3OrKleene() {
        assertEquals(TRUE, TRUE.or(TRUE));
        assertEquals(TRUE, TRUE.or(FALSE));
        assertEquals(TRUE, TRUE.or(UNKNOWN));
        assertEquals(TRUE, FALSE.or(TRUE));
        assertEquals(FALSE, FALSE.or(FALSE));
        assertEquals(UNKNOWN, FALSE.or(UNKNOWN));
        assertEquals(TRUE, UNKNOWN.or(TRUE));
        assertEquals(UNKNOWN, UNKNOWN.or(FALSE));
        assertEquals(UNKNOWN, UNKNOWN.or(UNKNOWN));
    }

    @Test
    void bool3AndOrNullArgumentThrows() {
        assertThrows(NullPointerException.class, () -> TRUE.and(null));
        assertThrows(NullPointerException.class, () -> UNKNOWN.or(null));
    }

    @Test
    void bool3IsTrueOnlyForTrue() {
        assertTrue(TRUE.isTrue());
        assertFalse(FALSE.isTrue());
        assertFalse(UNKNOWN.isTrue());
    }

    @Test
    void bool3ToBoolean() {
        assertEquals(Boolean.TRUE, TRUE.toBoolean());
        assertEquals(Boolean.FALSE, FALSE.toBoolean());
        assertNull(UNKNOWN.toBoolean());
    }

    @Test
    void bool3OfAndOfNullable() {
        assertEquals(TRUE, Bool3.of(true));
        assertEquals(FALSE, Bool3.of(false));
        assertEquals(TRUE, Bool3.ofNullable(Boolean.TRUE));
        assertEquals(FALSE, Bool3.ofNullable(Boolean.FALSE));
        assertEquals(UNKNOWN, Bool3.ofNullable(null));
    }

    // (2) NULL

    @Test
    void nullOperandGivesUnknown() {
        assertEquals(UNKNOWN, Values.eq(null, 30L));
        assertEquals(UNKNOWN, Values.eq(30L, null));
        assertEquals(UNKNOWN, Values.eq(null, null));
        assertEquals(UNKNOWN, Values.ne(null, 30L));
        assertEquals(UNKNOWN, Values.lt(null, 30L));
        assertEquals(UNKNOWN, Values.le(30L, null));
        assertEquals(UNKNOWN, Values.gt(null, 30L));
        assertEquals(UNKNOWN, Values.ge(30L, null));
    }

    @Test
    void notEqualFilterSkipsNullAge() {
        List<Long> ages = Arrays.asList(25L, null, 40L);
        List<Long> kept = new ArrayList<>();
        for (Long age : ages) {
            if (Values.ne(age, 30L).isTrue()) {
                kept.add(age);
            }
        }
        assertEquals(List.of(25L, 40L), kept);
    }

    // (3) veliki brojevi (izvan Long cachea)

    @Test
    void largeLongsComparedByValueNotIdentity() {
        for (String s : new String[] {"1000", "100000", String.valueOf(Long.MAX_VALUE)}) {
            Long a = Long.valueOf(Long.parseLong(s));
            Long b = Long.valueOf(Long.parseLong(s));
            assertNotSame(a, b);
            assertEquals(TRUE, Values.eq(a, b));
            assertEquals(FALSE, Values.ne(a, b));
            assertEquals(0, Values.compare(a, b));
        }
    }

    @Test
    void extremeLongsNoOverflow() {
        assertTrue(Values.compare(Long.MIN_VALUE, Long.MAX_VALUE) < 0);
        assertTrue(Values.compare(Long.MAX_VALUE, Long.MIN_VALUE) > 0);
        assertEquals(TRUE, Values.lt(Long.MIN_VALUE, Long.MAX_VALUE));
    }

    // (4) String

    @Test
    @SuppressWarnings("StringOperationCanBeSimplified")
    void stringsComparedByValue() {
        String a = new String("abc");
        String b = "abc";
        assertNotSame(a, b);
        assertEquals(TRUE, Values.eq(a, b));
        assertEquals(TRUE, Values.lt("Ada", "Ben"));
        assertEquals(TRUE, Values.lt("B", "a"));
        assertEquals(TRUE, Values.ge("Cy", "Cy"));
    }

    // (5) Boolean

    @Test
    void booleansCompared() {
        assertEquals(TRUE, Values.lt(false, true));
        assertEquals(TRUE, Values.eq(true, true));
    }

    // (6) nekompatibilni carrieri

    @Test
    void incomparableCarriersThrow() {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> Values.compare(1L, "1"));
        assertEquals("incomparable values: Long and String", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> Values.eq(1L, "1"));
        IllegalArgumentException e2 =
                assertThrows(IllegalArgumentException.class, () -> Values.compare(1L, 1));
        assertEquals("incomparable values: Long and Integer", e2.getMessage());
        assertThrows(NullPointerException.class, () -> Values.compare(null, 1L));
    }

    // (7) toBool3

    @Test
    void toBool3() {
        assertEquals(UNKNOWN, Values.toBool3(null));
        assertEquals(TRUE, Values.toBool3(true));
        assertEquals(FALSE, Values.toBool3(false));
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> Values.toBool3(1L));
        assertEquals("not a boolean value: 1", e.getMessage());
    }

    // (8) compatible

    @Test
    void compatibleTypes() {
        assertTrue(Values.compatible(Type.INTEGER, Type.BIGINT));
        assertTrue(Values.compatible(Type.BIGINT, Type.INTEGER));
        assertTrue(Values.compatible(Type.TEXT, Type.TEXT));
        assertFalse(Values.compatible(Type.INTEGER, Type.TEXT));
        assertFalse(Values.compatible(Type.BOOLEAN, Type.INTEGER));
        assertFalse(Values.compatible(Type.TEXT, Type.BOOLEAN));
        assertThrows(NullPointerException.class, () -> Values.compatible(null, Type.TEXT));
    }
}
