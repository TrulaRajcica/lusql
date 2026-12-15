package com.algebra.lusql.evalhidden;

import com.algebra.lusql.util.BuildInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja B1 — sub-agent ga nikad ne vidi. */
class BuildInfoHiddenTest {

    @Test
    void valuesFromNotes() {
        assertEquals("lusql", BuildInfo.NAME);
        assertEquals("lusql 0.4 (pass-tier)", BuildInfo.describe());
    }
}
