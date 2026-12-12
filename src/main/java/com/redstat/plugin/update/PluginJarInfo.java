package com.redstat.plugin.update;

/** Identifying fields read from a downloaded plugin jar. */
public record PluginJarInfo(String name, String version, String main) {
}
