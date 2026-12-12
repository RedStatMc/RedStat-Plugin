package com.redstat.plugin.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FilePluginInstallerTest {

    @TempDir
    Path tempDir;

    private final FilePluginInstaller installer = new FilePluginInstaller();

    @Test
    void replacesTheJarAndPreservesThePreviousContentsInABackup() throws Exception {
        Path target = tempDir.resolve("plugins/redstat-1.2.7-all.jar");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "old-jar", StandardCharsets.UTF_8);
        Path downloaded = tempDir.resolve("download/redstat-1.3.0-all.jar");
        Files.createDirectories(downloaded.getParent());
        Files.writeString(downloaded, "new-jar", StandardCharsets.UTF_8);
        Path backups = tempDir.resolve("plugins/Redstat/backups");

        InstallResult result = installer.install(downloaded, target, backups, "1.2.7");

        assertEquals("new-jar", Files.readString(target));
        assertTrue(Files.isRegularFile(result.backupJar()));
        assertEquals("old-jar", Files.readString(result.backupJar()));
        assertTrue(result.backupJar().getFileName().toString().startsWith("redstat-1.2.7-"));
        assertTrue(result.backupJar().startsWith(backups.toAbsolutePath()));
    }

    @Test
    void repeatedInstallsNeverOverwriteAnEarlierBackup() throws Exception {
        Path target = tempDir.resolve("plugins/redstat.jar");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "v1", StandardCharsets.UTF_8);
        Path backups = tempDir.resolve("backups");
        Path first = tempDir.resolve("download/one.jar");
        Files.createDirectories(first.getParent());
        Files.writeString(first, "v2", StandardCharsets.UTF_8);
        Path second = tempDir.resolve("download/two.jar");
        Files.writeString(second, "v3", StandardCharsets.UTF_8);

        InstallResult firstResult = installer.install(first, target, backups, "1.2.7");
        InstallResult secondResult = installer.install(second, target, backups, "1.2.8");

        assertEquals("v3", Files.readString(target));
        assertEquals("v1", Files.readString(firstResult.backupJar()));
        assertEquals("v2", Files.readString(secondResult.backupJar()));
        try (var files = Files.list(backups)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void aMissingTargetIsNeverReplaced() throws Exception {
        Path target = tempDir.resolve("plugins/missing.jar");
        Path downloaded = tempDir.resolve("download/new.jar");
        Files.createDirectories(downloaded.getParent());
        Files.writeString(downloaded, "new", StandardCharsets.UTF_8);

        assertThrows(UpdateException.class,
                () -> installer.install(downloaded, target, tempDir.resolve("backups"), "1.2.7"));
        assertTrue(Files.notExists(target));
    }

    @Test
    void backupDirectoryIsCreatedAndOriginalIsReadableAfterSuccess() throws Exception {
        byte[] oldBytes = {1, 2, 3, 4};
        Path target = tempDir.resolve("plugins/redstat.jar");
        Files.createDirectories(target.getParent());
        Files.write(target, oldBytes);
        Path downloaded = Files.writeString(tempDir.resolve("new.jar"), "new",
                StandardCharsets.UTF_8);

        InstallResult result = installer.install(downloaded, target,
                tempDir.resolve("deep/nested/backups"), "1.2.7");

        assertArrayEquals(oldBytes, Files.readAllBytes(result.backupJar()));
    }
}
