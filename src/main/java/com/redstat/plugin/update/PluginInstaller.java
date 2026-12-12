package com.redstat.plugin.update;

import java.nio.file.Path;

/** Replaces the installed plugin jar, keeping a recoverable backup. */
@FunctionalInterface
public interface PluginInstaller {

    /**
     * @param downloadedJar a fully validated jar
     * @param targetJar     the currently installed jar, which must remain intact on failure
     * @param backupDir     where the previous jar is preserved
     * @param installedVersion version label used in the backup file name
     */
    InstallResult install(Path downloadedJar, Path targetJar, Path backupDir,
                          String installedVersion) throws UpdateException;
}
