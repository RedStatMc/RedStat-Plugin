package com.redstat.plugin.update;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReleaseAssetSelectorTest {

    private final ReleaseAssetSelector selector = new ReleaseAssetSelector();

    private static ReleaseAsset asset(String name) {
        return new ReleaseAsset(name, URI.create("https://github.com/example/" + name), 10, null);
    }

    @Test
    void picksTheShadedJarForTheReleaseVersionAndIgnoresSources() throws Exception {
        ReleaseInfo release = new ReleaseInfo("v1.3.0", "1.3.0", null, false, false, List.of(
                asset("redstat-1.3.0-sources.jar"),
                asset("redstat-1.3.0-javadoc.jar"),
                asset("redstat-1.2.9-all.jar"),
                asset("redstat-1.3.0-all.jar.sha256"),
                asset("redstat-1.3.0-all.jar")));

        ReleaseAsset selected = selector.select(release, ReleaseVersion.parse("1.3.0"));

        assertEquals("redstat-1.3.0-all.jar", selected.name());
    }

    @Test
    void missingAssetsFailWithTheAvailableNames() {
        ReleaseInfo release = new ReleaseInfo("v1.3.0", "1.3.0", null, false, false, List.of(
                asset("redstat-1.3.0-sources.jar"),
                new ReleaseAsset("notes.txt", URI.create("https://github.com/example/notes.txt"), 1, null)));

        UpdateException error = assertThrows(UpdateException.class,
                () -> selector.select(release, ReleaseVersion.parse("1.3.0")));

        assertTrue(error.getMessage().contains("no compatible"));
        assertTrue(error.getMessage().contains("redstat-1.3.0-sources.jar"));
        assertTrue(error.getMessage().contains("notes.txt"));
    }

    @Test
    void insecureDownloadUrlsAreNeverSelected() {
        ReleaseInfo release = new ReleaseInfo("v1.3.0", "1.3.0", null, false, false, List.of(
                new ReleaseAsset("redstat-1.3.0-all.jar",
                        URI.create("http://example.test/redstat-1.3.0-all.jar"), 10, null)));

        assertThrows(UpdateException.class,
                () -> selector.select(release, ReleaseVersion.parse("1.3.0")));
    }
}
