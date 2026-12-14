package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class SmokeTest {

    @Test
    void nameIsLusql() {
        assertEquals("lusql", Lusql.NAME);
    }

    @Test
    void versionIsNotBlank() {
        assertFalse(Lusql.VERSION.isBlank());
    }
}
