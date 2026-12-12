package com.redstat.plugin.update;

import java.net.URI;
import java.nio.file.Path;

/** Downloads one release asset into a local file. */
@FunctionalInterface
public interface ReleaseDownloader {

    /**
     * Download {@code source} into {@code destination}.
     *
     * @param maxBytes hard upper bound; implementations must abort above it
     */
    void download(URI source, Path destination, long maxBytes) throws UpdateException;
}
