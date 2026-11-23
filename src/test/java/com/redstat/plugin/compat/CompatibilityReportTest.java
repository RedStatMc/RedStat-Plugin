package com.redstat.plugin.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure version/allowlist logic of the compatibility snapshot. */
class CompatibilityReportTest {

    @Test
    void supportsJava21AndNewerButNotOlder() {
        assertTrue(CompatibilityReport.javaMajor("21.0.2") >= 21);
        assertTrue(CompatibilityReport.javaMajor("25") >= 21);
        assertTrue(CompatibilityReport.javaMajor("1.8.0_302") == 8);
        assertEquals(17, CompatibilityReport.javaMajor("17.0.9"));

        assertTrue(new CompatibilityReport("21", false, "1.21.4").supported());
        assertTrue(new CompatibilityReport("25.0.1", false, "26.3").supported());
        assertFalse(new CompatibilityReport("17.0.9", false, "1.21.4").supported());
        assertFalse(new CompatibilityReport("1.8.0_302", false, "1.21.4").supported());
    }

    @Test
    void java21BytecodeOnA26ServerIsStillReportedSupported() {
        // 26.x server jars need Java 25 to start, but our bytecode target is 21
        // and Java 21 bytecode loads on Java 25. This is a static gate, not an
        // integration-test pass claim (all matrix rows remain "untested").
        CompatibilityReport report = new CompatibilityReport("21.0.2", false, "26.3-R0.1-SNAPSHOT");
        assertTrue(report.supported());
        assertEquals("26.3", report.minecraftVersion());
    }

    @Test
    void onlyReleasedMatrixVersionsAreAllowed() {
        assertTrue(CompatibilityReport.isKnownMinecraftVersion("1.21"));
        assertTrue(CompatibilityReport.isKnownMinecraftVersion("1.21.11"));
        assertTrue(CompatibilityReport.isKnownMinecraftVersion("26.3"));
        assertFalse(CompatibilityReport.isKnownMinecraftVersion("1.21.2")); // never published
        assertFalse(CompatibilityReport.isKnownMinecraftVersion("26.3-rc-3")); // pre-release
        assertFalse(CompatibilityReport.isKnownMinecraftVersion("1.20.6"));
        assertFalse(CompatibilityReport.isKnownMinecraftVersion(null));
        assertFalse(new CompatibilityReport("21", false, "1.21.2-R0.1-SNAPSHOT").supported());
        assertFalse(new CompatibilityReport("21", false, null).supported());
    }

    @Test
    void normalizesBukkitVersionStrings() {
        assertEquals("1.21.4", CompatibilityReport.normalizeMinecraftVersion("1.21.4-R0.1-SNAPSHOT"));
        assertEquals("26.3", CompatibilityReport.normalizeMinecraftVersion("26.3-R0.1-SNAPSHOT"));
        assertEquals("1.21", CompatibilityReport.normalizeMinecraftVersion("1.21"));
        assertEquals("unknown", CompatibilityReport.normalizeMinecraftVersion(null));
        assertEquals("unknown", CompatibilityReport.normalizeMinecraftVersion("  "));
        assertEquals("custom", CompatibilityReport.normalizeMinecraftVersion("custom"));
    }
}
