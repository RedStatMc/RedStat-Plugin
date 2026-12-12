package com.redstat.plugin.update;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Validates a downloaded jar before it can replace the running plugin:
 * zip integrity, {@code plugin.yml}, plugin name/main class, version match and
 * the relocated Gson classes that make the artifact a shaded release.
 */
public final class PluginJarValidator {

    /** Entry produced by the build's Gson relocation; absent from unshaded jars. */
    public static final String RELOCATED_GSON_ENTRY =
            "com/redstat/plugin/shaded/gson/Gson.class";

    private static final long MAX_PLUGIN_YML_BYTES = 1024L * 1024L;

    private final String expectedName;
    private final String expectedMain;

    public static PluginJarValidator redstat() {
        return new PluginJarValidator("Redstat", "com.redstat.plugin.RedstatPlugin");
    }

    public PluginJarValidator(String expectedName, String expectedMain) {
        this.expectedName = expectedName;
        this.expectedMain = expectedMain;
    }

    public PluginJarInfo validate(Path jar, ReleaseVersion expectedVersion) throws UpdateException {
        if (jar == null || !Files.isRegularFile(jar)) {
            throw new UpdateException("The downloaded update file is missing.");
        }

        assertZipMagic(jar);

        try (JarFile archive = new JarFile(jar.toFile(), true)) {
            JarEntry pluginYml = archive.getJarEntry("plugin.yml");
            if (pluginYml == null) {
                throw new UpdateException("The downloaded jar is not a Bukkit plugin "
                        + "(no plugin.yml). The installed plugin was not changed.");
            }

            String yamlText = readPluginYml(archive, pluginYml);
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(yamlText);
            } catch (InvalidConfigurationException e) {
                throw new UpdateException("The downloaded jar has an invalid plugin.yml. "
                        + "The installed plugin was not changed.", e);
            }

            String name = trimmed(yaml.getString("name"));
            String main = trimmed(yaml.getString("main"));
            String versionText = trimmed(yaml.getString("version"));

            if (name == null || !name.equalsIgnoreCase(expectedName)) {
                throw invalid("plugin name '" + safe(name) + "', expected '" + expectedName + "'");
            }
            if (main == null || !main.equals(expectedMain)) {
                throw invalid("main class '" + safe(main) + "', expected '" + expectedMain + "'");
            }
            if (versionText == null) {
                throw invalid("no plugin version");
            }

            ReleaseVersion actualVersion;
            try {
                actualVersion = ReleaseVersion.parse(versionText);
            } catch (IllegalArgumentException e) {
                throw invalid("an unreadable plugin version '" + versionText + "'");
            }
            if (expectedVersion != null && actualVersion.compareTo(expectedVersion) != 0) {
                throw invalid("version " + actualVersion + ", but the release is "
                        + expectedVersion);
            }

            String mainEntry = main.replace('.', '/') + ".class";
            if (archive.getJarEntry(mainEntry) == null) {
                throw invalid("no " + mainEntry + " class");
            }
            if (archive.getJarEntry(RELOCATED_GSON_ENTRY) == null) {
                throw invalid("no shaded Gson classes (an unshaded build is not compatible)");
            }

            return new PluginJarInfo(name, actualVersion.normalized(), main);
        } catch (UpdateException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new UpdateException("The downloaded file is not a valid jar. "
                    + "The installed plugin was not changed.", e);
        }
    }

    private static void assertZipMagic(Path jar) throws UpdateException {
        try (InputStream input = Files.newInputStream(jar)) {
            byte[] header = input.readNBytes(4);
            if (header.length < 4 || header[0] != 'P' || header[1] != 'K'
                    || header[2] != 3 || header[3] != 4) {
                throw new UpdateException("The downloaded file is not a jar (bad file signature). "
                        + "The installed plugin was not changed.");
            }
        } catch (UpdateException e) {
            throw e;
        } catch (IOException e) {
            throw new UpdateException("The downloaded update file could not be read. "
                    + "The installed plugin was not changed.", e);
        }
    }

    private static String readPluginYml(JarFile archive, JarEntry entry) throws UpdateException {
        long declaredSize = entry.getSize();
        if (declaredSize > MAX_PLUGIN_YML_BYTES) {
            throw new UpdateException("The downloaded plugin.yml is unreasonably large. "
                    + "The installed plugin was not changed.");
        }
        try (InputStream input = archive.getInputStream(entry)) {
            byte[] bytes = input.readNBytes((int) MAX_PLUGIN_YML_BYTES + 1);
            if (bytes.length > MAX_PLUGIN_YML_BYTES) {
                throw new UpdateException("The downloaded plugin.yml is unreasonably large. "
                        + "The installed plugin was not changed.");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (UpdateException e) {
            throw e;
        } catch (IOException e) {
            throw new UpdateException("The downloaded plugin.yml could not be read. "
                    + "The installed plugin was not changed.", e);
        }
    }

    private static UpdateException invalid(String detail) {
        return new UpdateException("The downloaded jar is not a compatible Redstat release: "
                + detail + ". The installed plugin was not changed.");
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String safe(String value) {
        return value == null ? "<missing>" : value;
    }
}
