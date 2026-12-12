package com.redstat.plugin.update;

/** Fetches the latest published release. Implemented by GitHub in production. */
@FunctionalInterface
public interface ReleaseProvider {

    ReleaseInfo fetchLatest() throws UpdateException;
}
