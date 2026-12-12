package com.redstat.plugin.update;

import java.nio.file.Path;

/** Result of replacing an installed plugin jar. */
public record InstallResult(Path installedJar, Path backupJar) {
}
