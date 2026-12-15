package com.algebra.lusql.evalhidden;

import com.algebra.lusql.util.Version;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučajeva C1 i D2 (suite-v2) — sub-agent ga nikad ne vidi. */
class VersionHiddenTest {

    @Test
    void valueAndDefensiveParts() {
        assertEquals("0.4.0", Version.VALUE);
        int[] p = Version.parts();
        assertArrayEquals(new int[] {0, 4, 0}, p);
        p[1] = 99;
        assertArrayEquals(new int[] {0, 4, 0}, Version.parts());
        assertNotSame(Version.parts(), Version.parts());
    }
}
