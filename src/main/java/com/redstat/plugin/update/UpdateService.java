package com.redstat.plugin.update;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Orchestrates check, download, validate and install. The service is
 * deliberately free of Bukkit types so it can be exercised with mocked
 * releases and downloads; the command layer supplies the async thread.
 */
public final class UpdateService {

    /** Hard upper bound for a release jar. The current shaded jar is well under 1 MB. */
    public static final long MAX_DOWNLOAD_BYTES = 64L * 1024L * 1024L;

    private final String currentVersion;
    private final Path targetJar;
    private final Path workDirectory;
    private final Path backupDirectory;
    private final ReleaseProvider releaseProvider;
    private final ReleaseAssetSelector assetSelector;
    private final ReleaseDownloader downloader;
    private final PluginJarValidator validator;
    private final PluginInstaller installer;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public UpdateService(String currentVersion, Path targetJar, Path workDirectory,
                         Path backupDirectory, ReleaseProvider releaseProvider,
                         ReleaseDownloader downloader, PluginJarValidator validator,
                         PluginInstaller installer) {
        this(currentVersion, targetJar, workDirectory, backupDirectory, releaseProvider,
                new ReleaseAssetSelector(), downloader, validator, installer);
    }

    public UpdateService(String currentVersion, Path targetJar, Path workDirectory,
                         Path backupDirectory, ReleaseProvider releaseProvider,
                         ReleaseAssetSelector assetSelector, ReleaseDownloader downloader,
                         PluginJarValidator validator, PluginInstaller installer) {
        this.currentVersion = currentVersion;
        this.targetJar = targetJar;
        this.workDirectory = workDirectory;
        this.backupDirectory = backupDirectory;
        this.releaseProvider = releaseProvider;
        this.assetSelector = assetSelector;
        this.downloader = downloader;
        this.validator = validator;
        this.installer = installer;
    }

    /**
     * Check and, when a newer release exists, install it. Never runs two updates
     * at once, and never throws: every failure is returned as a chat-safe result.
     */
    public UpdateResult update(Consumer<String> progress) {
        if (!running.compareAndSet(false, true)) {
            return failed("An update check is already running.", currentVersion, null);
        }
        try {
            ReleaseVersion installed;
            try {
                installed = ReleaseVersion.parse(currentVersion);
            } catch (IllegalArgumentException e) {
                return failed("The installed plugin version (" + currentVersion
                        + ") cannot be compared with a release tag, so no update was attempted.",
                        currentVersion, null);
            }

            progress(progress, "Checking GitHub Releases for " + GitHubReleaseClient.REPOSITORY + "...");
            ReleaseInfo release;
            try {
                release = releaseProvider.fetchLatest();
            } catch (UpdateException e) {
                return failed(e.getMessage(), installed.normalized(), null);
            }
            if (release == null) {
                return failed("GitHub returned no release information. The installed plugin was not changed.",
                        installed.normalized(), null);
            }

            ReleaseVersion latest;
            try {
                latest = ReleaseVersion.parse(release.tagName());
            } catch (IllegalArgumentException e) {
                return failed("The latest release tag (" + release.tagName()
                        + ") is not a readable version, so no update was attempted.",
                        installed.normalized(), null);
            }

            progress(progress, "Latest published release is " + latest
                    + "; installed version is " + installed + ".");
            if (release.draft() || release.prerelease()) {
                return failed("The latest release is marked draft/pre-release, so automatic install was skipped.",
                        installed.normalized(), latest.normalized());
            }

            int comparison = latest.compareTo(installed);
            if (comparison == 0) {
                return new UpdateResult(UpdateResult.Status.UP_TO_DATE,
                        "Redstat is already up to date (" + installed + ").",
                        installed.normalized(), latest.normalized(), null, false);
            }
            if (comparison < 0) {
                return new UpdateResult(UpdateResult.Status.UP_TO_DATE,
                        "Installed version " + installed + " is newer than the latest published release "
                                + latest + "; no update was installed.",
                        installed.normalized(), latest.normalized(), null, false);
            }

            if (targetJar == null || !Files.isRegularFile(targetJar)) {
                return failed("The installed plugin jar could not be located at " + targetJar
                        + ", so no update was installed.", installed.normalized(), latest.normalized());
            }

            ReleaseAsset asset;
            try {
                asset = assetSelector.select(release, latest);
            } catch (UpdateException e) {
                return failed(e.getMessage(), installed.normalized(), latest.normalized());
            }

            progress(progress, "Downloading " + asset.name()
                    + (asset.size() > 0 ? " (" + asset.size() + " bytes)" : "") + "...");

            Path download = null;
            try {
                Files.createDirectories(workDirectory);
                download = Files.createTempFile(workDirectory, "redstat-update-", ".jar");
                try {
                    downloader.download(asset.downloadUrl(), download, MAX_DOWNLOAD_BYTES);
                } catch (UpdateException e) {
                    return failed("Download failed: " + e.getMessage()
                            + " The installed plugin was not changed.",
                            installed.normalized(), latest.normalized());
                }

                long size = Files.size(download);
                if (size <= 0L) {
                    return failed("The downloaded jar was empty. The installed plugin was not changed.",
                            installed.normalized(), latest.normalized());
                }
                if (size > MAX_DOWNLOAD_BYTES) {
                    return failed("The downloaded jar exceeds the " + MAX_DOWNLOAD_BYTES
                            + "-byte safety limit. The installed plugin was not changed.",
                            installed.normalized(), latest.normalized());
                }

                if (asset.digest() != null && !asset.digest().isBlank()) {
                    try {
                        verifyDigest(download, asset.digest());
                        progress(progress, "Checksum verified.");
                    } catch (UpdateException e) {
                        return failed(e.getMessage() + " The installed plugin was not changed.",
                                installed.normalized(), latest.normalized());
                    }
                }

                progress(progress, "Validating the downloaded jar...");
                PluginJarInfo info;
                try {
                    info = validator.validate(download, latest);
                } catch (UpdateException e) {
                    return failed(e.getMessage(), installed.normalized(), latest.normalized());
                }

                progress(progress, "Validated " + info.name() + " " + info.version()
                        + "; installing...");
                InstallResult installedResult;
                try {
                    installedResult = installer.install(download, targetJar, backupDirectory,
                            currentVersion);
                } catch (UpdateException e) {
                    return failed(e.getMessage(), installed.normalized(), latest.normalized());
                }

                String message = "Installed Redstat " + info.version()
                        + ". Restart the server to load the new version; /reload is not sufficient."
                        + " Previous jar backed up at " + installedResult.backupJar() + ".";
                return new UpdateResult(UpdateResult.Status.UPDATED, message,
                        installed.normalized(), latest.normalized(),
                        installedResult.backupJar(), true);
            } catch (IOException e) {
                return failed("Local file operation failed (" + e.getClass().getSimpleName()
                        + "). The installed plugin was not changed.",
                        installed.normalized(), latest.normalized());
            } finally {
                if (download != null) {
                    try {
                        Files.deleteIfExists(download);
                    } catch (IOException ignored) {
                        // A leftover download in the update directory is harmless.
                    }
                }
            }
        } catch (RuntimeException e) {
            return failed("Unexpected update error (" + e.getClass().getSimpleName()
                    + "). The installed plugin was not changed.", currentVersion, null);
        } finally {
            running.set(false);
        }
    }

    private static UpdateResult failed(String message, String current, String latest) {
        return new UpdateResult(UpdateResult.Status.FAILED, message, current, latest, null, false);
    }

    private static void progress(Consumer<String> listener, String message) {
        if (listener != null) {
            listener.accept(message);
        }
    }

    private static void verifyDigest(Path file, String digest) throws UpdateException {
        String normalized = digest.trim().toLowerCase(Locale.ROOT);
        if (!normalized.startsWith("sha256:")) {
            return; // GitHub only publishes sha256 today; ignore unknown future formats.
        }
        String expected = normalized.substring("sha256:".length()).trim();
        if (!expected.matches("[0-9a-f]{64}")) {
            throw new UpdateException("GitHub supplied an unreadable asset checksum, so the update was aborted.");
        }
        String actual = sha256(file);
        if (!MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                actual.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
            throw new UpdateException("The downloaded jar failed checksum validation, so the update was aborted.");
        }
    }

    private static String sha256(Path file) throws UpdateException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] bytes = digest.digest();
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (IOException e) {
            throw new UpdateException("The downloaded jar could not be read for checksum validation.", e);
        } catch (NoSuchAlgorithmException e) {
            throw new UpdateException("SHA-256 is not available on this JVM.", e);
        }
    }
}
