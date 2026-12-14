package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TypeTest {

    @Test
    void carrierZaSvakiTip() {
        assertEquals(Long.class, Type.INTEGER.carrier());
        assertEquals(Long.class, Type.BIGINT.carrier());
        assertEquals(String.class, Type.TEXT.carrier());
        assertEquals(Boolean.class, Type.BOOLEAN.carrier());
    }

    @Test
    void nullJePrihvatljivZaSveTipove() {
        for (Type t : Type.values()) {
            assertTrue(t.accepts(null), "NULL mora biti prihvatljiv za " + t);
        }
    }

    @Test
    void odgovarajuciCarrierJePrihvacen() {
        assertTrue(Type.INTEGER.accepts(1L));
        assertTrue(Type.BIGINT.accepts(5L));
        assertTrue(Type.TEXT.accepts("x"));
        assertTrue(Type.BOOLEAN.accepts(true));
    }

    @Test
    void nemaImplicitneKoercije() {
        assertFalse(Type.INTEGER.accepts(1));
        assertFalse(Type.INTEGER.accepts("1"));
        assertFalse(Type.TEXT.accepts(1L));
        assertFalse(Type.BOOLEAN.accepts("true"));
        assertFalse(Type.BIGINT.accepts(1.0));
    }

    @Test
    void cetiriTipa() {
        assertEquals(4, Type.values().length);
    }
}
