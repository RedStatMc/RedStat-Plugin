package com.redstat.plugin.update;

import java.nio.file.Path;

/** Outcome of one update check/install run. Messages are safe to show in chat. */
public record UpdateResult(
        Status status,
        String message,
        String currentVersion,
        String latestVersion,
        Path backupJar,
        boolean restartRequired
) {
    public enum Status {
        UP_TO_DATE,
        UPDATED,
        FAILED
    }
}
