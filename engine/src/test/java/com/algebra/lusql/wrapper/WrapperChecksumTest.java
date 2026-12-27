package com.algebra.lusql.wrapper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WrapperChecksumTest {

    static final String EXPECTED_SHA256 = "4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b";

    private static Properties load() throws IOException {
        Properties props = new Properties();
        try (var reader = Files.newBufferedReader(Path.of("gradle/wrapper/gradle-wrapper.properties"))) {
            props.load(reader);
        }
        return props;
    }

    @Test
    void sha256SumIsPresentAndWellFormed() throws IOException {
        String sum = load().getProperty("distributionSha256Sum");
        assertNotNull(sum, "distributionSha256Sum mora postojati");
        assertTrue(sum.matches("^[0-9a-f]{64}$"), "sha256 mora imati 64 mala heksadecimalna znaka: " + sum);
    }

    @Test
    void sha256SumMatchesOfficialChecksum() throws IOException {
        String sum = load().getProperty("distributionSha256Sum");
        assertEquals(EXPECTED_SHA256, sum);
    }

    @Test
    void distributionUrlStillPointsToGradle993Bin() throws IOException {
        String url = load().getProperty("distributionUrl");
        assertNotNull(url, "distributionUrl mora postojati");
        assertTrue(url.endsWith("/gradle-9.9.3-bin.zip"), "distributionUrl: " + url);
    }
}
