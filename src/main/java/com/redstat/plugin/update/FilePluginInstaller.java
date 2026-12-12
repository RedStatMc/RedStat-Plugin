package com.redstat.plugin.update;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Copies the current jar into a backup directory, stages the new jar next to
 * the installed one and replaces it with an atomic move where the filesystem
 * supports it. If anything fails the previous jar is left in place (or restored
 * from the backup) and the caller gets the backup path for manual recovery.
 */
public final class FilePluginInstaller implements PluginInstaller {

    private static final DateTimeFormatter BACKUP_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    @Override
    public InstallResult install(Path downloadedJar, Path targetJar, Path backupDir,
                                 String installedVersion) throws UpdateException {
        if (downloadedJar == null || !Files.isRegularFile(downloadedJar)) {
            throw new UpdateException("The downloaded update file is missing. "
                    + "The installed plugin was not changed.");
        }
        if (targetJar == null || !Files.isRegularFile(targetJar)) {
            throw new UpdateException("The installed plugin jar could not be found at "
                    + targetJar + ". No update was installed.");
        }
        if (backupDir == null) {
            throw new UpdateException("No backup directory is configured. "
                    + "The installed plugin was not changed.");
        }

        Path absoluteTarget = targetJar.toAbsolutePath();
        Path parent = absoluteTarget.getParent();
        if (parent == null) {
            throw new UpdateException("The installed plugin jar has no parent directory. "
                    + "The installed plugin was not changed.");
        }

        Path backup;
        try {
            Files.createDirectories(backupDir);
            backup = uniqueBackupPath(backupDir, installedVersion);
            Files.copy(absoluteTarget, backup);
        } catch (IOException e) {
            throw new UpdateException("Could not create a backup of the installed plugin, "
                    + "so the update was aborted. The installed plugin was not changed.", e);
        }

        Path staging = null;
        try {
            staging = Files.createTempFile(parent, ".redstat-update-", ".jar");
            Files.copy(downloadedJar, staging, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(staging) != Files.size(downloadedJar)) {
                throw new IOException("staged jar size does not match the download");
            }
            try {
                Files.move(staging, absoluteTarget,
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(staging, absoluteTarget, StandardCopyOption.REPLACE_EXISTING);
            }
            staging = null;
            return new InstallResult(absoluteTarget, backup.toAbsolutePath());
        } catch (IOException e) {
            boolean restored = restoreIfMissing(absoluteTarget, backup);
            String recovery = restored
                    ? "The previous jar is still installed."
                    : "The previous jar could not be restored automatically.";
            throw new UpdateException("Could not replace the installed plugin jar ("
                    + e.getClass().getSimpleName() + "). " + recovery
                    + " A backup is available at " + backup.toAbsolutePath()
                    + ". If the file is locked, stop the server, replace the jar manually and restart.",
                    e);
        } finally {
            if (staging != null) {
                try {
                    Files.deleteIfExists(staging);
                } catch (IOException ignored) {
                    // Best effort; a leftover hidden staging file is harmless.
                }
            }
        }
    }

    private static boolean restoreIfMissing(Path target, Path backup) {
        if (Files.exists(target)) {
            return true;
        }
        try {
            Files.copy(backup, target, StandardCopyOption.REPLACE_EXISTING);
            return Files.isRegularFile(target);
        } catch (IOException ignored) {
            return false;
        }
    }

    private static Path uniqueBackupPath(Path backupDir, String version) {
        String label = version == null ? "" : version.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9._-]+", "_");
        if (label.isEmpty()) {
            label = "unknown";
        }
        String base = "redstat-" + label + "-" + BACKUP_TIMESTAMP.format(Instant.now());
        Path candidate = backupDir.resolve(base + ".jar");
        int suffix = 1;
        while (Files.exists(candidate)) {
            candidate = backupDir.resolve(base + "-" + suffix + ".jar");
            suffix++;
        }
        return candidate;
    }
}
