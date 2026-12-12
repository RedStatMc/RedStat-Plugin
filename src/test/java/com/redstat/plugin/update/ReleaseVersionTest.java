package com.redstat.plugin.update;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseVersionTest {

    @Test
    void tagsAcceptAnOptionalPrefixAndNormalize() {
        assertEquals("1.3.0", ReleaseVersion.parse("v1.3.0").normalized());
        assertEquals("1.3.0", ReleaseVersion.parse("V1.3.0").normalized());
        assertEquals("1.3.0", ReleaseVersion.parse(" 1.3.0 ").normalized());
        assertEquals("1.3.0", ReleaseVersion.parse("1.3.0+build.7").normalized());
    }

    @Test
    void numericComponentsCompareAsNumbersNotText() {
        assertTrue(ReleaseVersion.parse("1.10.0").compareTo(ReleaseVersion.parse("1.9.9")) > 0);
        assertTrue(ReleaseVersion.parse("2.0").compareTo(ReleaseVersion.parse("1.99.99")) > 0);
        assertEquals(0, ReleaseVersion.parse("1.2").compareTo(ReleaseVersion.parse("1.2.0")));
    }

    @Test
    void prereleasesSortBeforeTheFinalRelease() {
        ReleaseVersion stable = ReleaseVersion.parse("1.3.0");
        ReleaseVersion beta = ReleaseVersion.parse("1.3.0-beta.1");
        ReleaseVersion beta2 = ReleaseVersion.parse("1.3.0-beta.2");
        assertTrue(beta.compareTo(stable) < 0);
        assertTrue(beta.compareTo(beta2) < 0);
        assertTrue(ReleaseVersion.parse("1.3.0-rc.1").compareTo(beta2) > 0);
        assertTrue(beta.isPrerelease());
        assertFalse(stable.isPrerelease());
    }

    @Test
    void invalidVersionsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse(null));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse(""));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse("v"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse("release-1"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse("1.2.x"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse("1.2.3-"));
        assertThrows(IllegalArgumentException.class, () -> ReleaseVersion.parse("1.2.3-a..b"));
    }
}
