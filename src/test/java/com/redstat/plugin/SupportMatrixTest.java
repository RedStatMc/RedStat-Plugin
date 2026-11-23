package com.redstat.plugin;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Keeps the compatibility allowlist and the documented support matrix in sync:
 * if a version row or the Folia column disappears, this test fails loudly.
 */
class SupportMatrixTest {

    private static Path matrixFile() throws IOException {
        Path dir = Path.of(System.getProperty("user.dir", ".")).toAbsolutePath();
        for (int i = 0; i < 6; i++) {
            Path candidate = dir.resolve("docs").resolve("SUPPORT_MATRIX.md");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            Path parent = dir.getParent();
            if (parent == null) {
                break;
            }
            dir = parent;
        }
        fail("docs/SUPPORT_MATRIX.md not found at or above " + dir);
        return null; // unreachable
    }

    @Test
    void matrixListsTheEndpointVersionsAndAFoliaColumn() throws IOException {
        String content = Files.readString(matrixFile(), StandardCharsets.UTF_8);

        assertNotNull(content);
        assertTrue(content.contains("Latest Folia build (channel)"),
                "matrix must have a dedicated Folia column");
        assertTrue(content.contains("| Minecraft version | Latest Paper build (channel) |"),
                "matrix table header changed");
        assertTrue(content.matches("(?s).*\\|\\s*`1\\.21`\\s*\\|.*"),
                "matrix must list Minecraft 1.21");
        assertTrue(content.matches("(?s).*\\|\\s*`26\\.3`\\s*\\|.*"),
                "matrix must list Minecraft 26.3");
        assertTrue(content.contains("Java 25"),
                "matrix must document the Java 25 requirement of 26.x server jars");
    }
}
