package com.redstat.plugin.update;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateServiceTest {

    private static final String ASSET_URL =
            "https://github.com/RedStatMc/RedStat-Plugin/releases/download/v1.3.0/redstat-1.3.0-all.jar";

    @TempDir
    Path tempDir;

    private Path target;
    private Path workDirectory;
    private Path backupDirectory;
    private Path downloadedJar;
    private List<String> progress;

    @BeforeEach
    void setUp() throws IOException {
        target = tempDir.resolve("plugins/redstat-1.2.7-all.jar");
        Files.createDirectories(target.getParent());
        Files.writeString(target, "installed-1.2.7", StandardCharsets.UTF_8);
        workDirectory = tempDir.resolve("Redstat/update");
        backupDirectory = tempDir.resolve("Redstat/backups");
        downloadedJar = TestJars.write(tempDir.resolve("fixtures/redstat-1.3.0-all.jar"), "1.3.0");
        progress = new ArrayList<>();
    }

    private UpdateService service(ReleaseProvider provider, ReleaseDownloader downloader) {
        return new UpdateService("1.2.7", target, workDirectory, backupDirectory,
                provider, downloader, PluginJarValidator.redstat(), new FilePluginInstaller());
    }

    private static ReleaseInfo release(ReleaseAsset... assets) {
        return new ReleaseInfo("v1.3.0", "1.3.0", null, false, false, List.of(assets));
    }

    private static ReleaseAsset jarAsset(String digest) {
        return new ReleaseAsset("redstat-1.3.0-all.jar", URI.create(ASSET_URL), 1234, digest);
    }

    private ReleaseDownloader copyDownloadedJar(Path source, int[] calls) {
        return (url, destination, maxBytes) -> {
            calls[0]++;
            try {
                Files.copy(source, destination, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new UpdateException("copy failed", e);
            }
        };
    }

    @Test
    void currentVersionReportsUpToDateWithoutDownloading() throws Exception {
        int[] calls = {0};
        ReleaseInfo current = new ReleaseInfo("v1.2.7", "1.2.7", null, false, false,
                List.of(jarAsset(null)));

        UpdateResult result = service(() -> current, copyDownloadedJar(downloadedJar, calls))
                .update(progress::add);

        assertEquals(UpdateResult.Status.UP_TO_DATE, result.status());
        assertTrue(result.message().contains("already up to date"));
        assertFalse(result.restartRequired());
        assertEquals(0, calls[0]);
        assertEquals("installed-1.2.7", Files.readString(target));
        assertTrue(progress.stream().anyMatch(line -> line.contains("Latest published release is 1.2.7")));
    }

    @Test
    void newerReleaseDownloadsValidatesBacksUpAndReplaces() throws Exception {
        int[] calls = {0};
        String checksum = "sha256:" + sha256(downloadedJar);
        ReleaseInfo newer = release(jarAsset(checksum));

        UpdateResult result = service(() -> newer, copyDownloadedJar(downloadedJar, calls))
                .update(progress::add);

        assertEquals(UpdateResult.Status.UPDATED, result.status());
        assertTrue(result.restartRequired());
        assertTrue(result.message().contains("Restart the server"));
        assertTrue(result.message().contains("backed up"));
        assertEquals(1, calls[0]);
        assertTrue(Files.isRegularFile(target));
        assertTrue(Files.isRegularFile(result.backupJar()));
        assertEquals("installed-1.2.7", Files.readString(result.backupJar()));
        assertEquals(Files.size(downloadedJar), Files.size(target));
        assertTrue(progress.stream().anyMatch(line -> line.contains("Checksum verified")));
        assertTrue(progress.stream().anyMatch(line -> line.contains("installing")));
    }

    @Test
    void invalidDownloadedJarLeavesTheInstalledJarUntouched() throws Exception {
        int[] calls = {0};
        Path invalid = Files.writeString(tempDir.resolve("fixtures/not-a-jar.jar"), "junk",
                StandardCharsets.UTF_8);

        UpdateResult result = service(() -> release(jarAsset(null)),
                copyDownloadedJar(invalid, calls)).update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("not changed"));
        assertEquals("installed-1.2.7", Files.readString(target));
        assertEquals(0, backupCount());
        assertEquals(0, temporaryDownloads());
    }

    @Test
    void checksumMismatchAbortsBeforeAnyBackupOrReplacement() throws Exception {
        int[] calls = {0};
        String wrong = "sha256:" + "0".repeat(64);

        UpdateResult result = service(() -> release(jarAsset(wrong)),
                copyDownloadedJar(downloadedJar, calls)).update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("checksum"));
        assertEquals("installed-1.2.7", Files.readString(target));
        assertEquals(0, backupCount());
        assertEquals(0, temporaryDownloads());
    }

    @Test
    void downloadFailureLeavesTheInstalledJarUntouched() throws Exception {
        ReleaseDownloader failing = (url, destination, maxBytes) -> {
            try {
                Files.writeString(destination, "partial", StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UpdateException("could not write partial download", e);
            }
            throw new UpdateException("network went away");
        };

        UpdateResult result = service(() -> release(jarAsset(null)), failing).update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("network went away"));
        assertEquals("installed-1.2.7", Files.readString(target));
        assertEquals(0, backupCount());
        assertEquals(0, temporaryDownloads());
    }

    @Test
    void aReplacementFailureIsReportedAndTheInstalledJarRemains() throws Exception {
        int[] calls = {0};
        PluginInstaller failingInstaller = (downloaded, target, backups, version) -> {
            throw new UpdateException("Could not replace the installed plugin jar; a backup is available.");
        };
        UpdateService service = new UpdateService("1.2.7", target, workDirectory, backupDirectory,
                () -> release(jarAsset(null)), copyDownloadedJar(downloadedJar, calls),
                PluginJarValidator.redstat(), failingInstaller);

        UpdateResult result = service.update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("Could not replace"));
        assertEquals("installed-1.2.7", Files.readString(target));
        assertEquals(0, backupCount());
        assertEquals(0, temporaryDownloads());
    }

    @Test
    void missingCompatibleAssetNeverStartsADownload() throws Exception {
        int[] calls = {0};
        ReleaseInfo release = new ReleaseInfo("v1.3.0", "1.3.0", null, false, false,
                List.of(new ReleaseAsset("redstat-1.3.0-sources.jar",
                        URI.create("https://github.com/example/sources.jar"), 10, null)));

        UpdateResult result = service(() -> release, copyDownloadedJar(downloadedJar, calls))
                .update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("no compatible"));
        assertEquals(0, calls[0]);
        assertEquals("installed-1.2.7", Files.readString(target));
    }

    @Test
    void releaseCheckFailureIsReportedWithoutTouchingTheJar() throws Exception {
        UpdateResult result = service(
                () -> {
                    throw new UpdateException("GitHub is temporarily unavailable");
                },
                copyDownloadedJar(downloadedJar, new int[]{0})).update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("unavailable"));
        assertEquals("installed-1.2.7", Files.readString(target));
    }

    @Test
    void unreadableInstalledVersionDisablesTheUpdate() throws Exception {
        UpdateService service = new UpdateService("dev-build", target, workDirectory, backupDirectory,
                () -> release(jarAsset(null)), copyDownloadedJar(downloadedJar, new int[]{0}),
                PluginJarValidator.redstat(), new FilePluginInstaller());

        UpdateResult result = service.update(progress::add);

        assertEquals(UpdateResult.Status.FAILED, result.status());
        assertTrue(result.message().contains("cannot be compared"));
    }

    private long backupCount() throws IOException {
        if (!Files.isDirectory(backupDirectory)) {
            return 0;
        }
        try (var files = Files.list(backupDirectory)) {
            return files.count();
        }
    }

    private long temporaryDownloads() throws IOException {
        if (!Files.isDirectory(workDirectory)) {
            return 0;
        }
        try (var files = Files.list(workDirectory)) {
            return files.count();
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = Files.readAllBytes(file);
        byte[] hash = digest.digest(bytes);
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(String.format(Locale.ROOT, "%02x", b));
        }
        return hex.toString();
    }
}
