package com.redstat.plugin.update;

import java.util.List;

/** The fields the updater needs from a GitHub release. */
public record ReleaseInfo(
        String tagName,
        String name,
        String htmlUrl,
        boolean draft,
        boolean prerelease,
        List<ReleaseAsset> assets
) {
    public ReleaseInfo {
        assets = assets == null ? List.of() : List.copyOf(assets);
    }
}
