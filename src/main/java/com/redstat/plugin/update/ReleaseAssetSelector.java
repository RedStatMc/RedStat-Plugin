package com.redstat.plugin.update;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Picks the plugin jar from a release. Checksum files, source/javadoc jars and
 * other non-plugin assets are ignored. The downloaded jar is still validated
 * in depth before it can replace anything.
 */
public final class ReleaseAssetSelector {

    /** Select the best compatible asset or fail with a readable list of what was available. */
    public ReleaseAsset select(ReleaseInfo release, ReleaseVersion expectedVersion) throws UpdateException {
        List<ReleaseAsset> candidates = release.assets().stream()
                .filter(ReleaseAssetSelector::isCompatibleJarName)
                .filter(asset -> "https".equalsIgnoreCase(asset.downloadUrl().getScheme()))
                .sorted(Comparator
                        .comparingInt((ReleaseAsset asset) -> score(asset, expectedVersion))
                        .reversed()
                        .thenComparing(ReleaseAsset::name))
                .toList();

        if (candidates.isEmpty()) {
            throw new UpdateException("Release " + release.tagName()
                    + " has no compatible Redstat plugin jar (expected something like redstat-"
                    + expectedVersion.normalized() + "-all.jar). Available assets: "
                    + describeAssets(release.assets()) + ". The installed plugin was not changed.");
        }
        return candidates.get(0);
    }

    private static boolean isCompatibleJarName(ReleaseAsset asset) {
        if (asset == null || asset.name() == null || asset.downloadUrl() == null) {
            return false;
        }
        String name = asset.name().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".jar") || !name.contains("redstat")) {
            return false;
        }
        return !name.contains("-sources")
                && !name.contains("-javadoc")
                && !name.contains("-dev")
                && !name.contains("-debug")
                && !name.contains("-plain");
    }

    private static int score(ReleaseAsset asset, ReleaseVersion version) {
        String name = asset.name().toLowerCase(Locale.ROOT);
        int score = 0;
        if (name.endsWith("-all.jar")) {
            score += 100;
        } else if (name.contains("shaded")) {
            score += 80;
        }
        if (name.contains(version.normalized().toLowerCase(Locale.ROOT))) {
            score += 40;
        }
        if (name.startsWith("redstat")) {
            score += 10;
        }
        return score;
    }

    private static String describeAssets(List<ReleaseAsset> assets) {
        if (assets == null || assets.isEmpty()) {
            return "none";
        }
        return assets.stream()
                .map(ReleaseAsset::name)
                .filter(name -> name != null && !name.isBlank())
                .reduce((left, right) -> left + ", " + right)
                .orElse("none");
    }
}
