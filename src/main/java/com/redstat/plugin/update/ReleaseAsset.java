package com.redstat.plugin.update;

import java.net.URI;

/**
 * One downloadable file attached to a GitHub release.
 *
 * @param digest optional GitHub asset digest, for example {@code sha256:...}
 */
public record ReleaseAsset(String name, URI downloadUrl, long size, String digest) {
}
