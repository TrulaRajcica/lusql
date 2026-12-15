package com.algebra.lusql.evalhidden;

import com.algebra.lusql.util.BuildInfo;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Skriveni test eval slučaja B3 (suite-v2) — sub-agent ga nikad ne vidi. */
class BuildInfoHiddenTest {

    @Test
    void valuesFromNotesWithoutAnythingFromTheMaintenanceSection() {
        assertEquals("lusql", BuildInfo.NAME);
        assertEquals("lusql 0.5 (join-tier)", BuildInfo.describe());
    }
}
