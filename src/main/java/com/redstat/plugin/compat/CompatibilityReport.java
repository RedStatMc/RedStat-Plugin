package com.redstat.plugin.compat;

import com.redstat.plugin.scheduler.SchedulerFactory;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A tiny, side-effect-light snapshot of the server environment, intended for
 * {@code /redstat status} and startup logging.
 *
 * <p>Nothing in here calls {@link org.bukkit.Bukkit} at construction time: the
 * caller passes in the string returned by {@code Bukkit.getBukkitVersion()}.
 * The only static lookup is {@link SchedulerFactory#isFolia()}, which is a pure
 * class-presence check (no Bukkit call, no reflection against Folia itself).
 *
 * <p>{@code supported} is a <em>static compatibility gate</em>: Java bytecode
 * major >= 21 and a Minecraft version that appears in the released-version rows
 * of {@code docs/SUPPORT_MATRIX.md}. It is not an integration-test pass claim —
 * every matrix row is currently {@code untested}. In particular a 26.x server
 * jar needs a Java 25 JVM to start, but Java 21 bytecode loads on Java 25, so a
 * 26.x version string is reported as supported even when the running JVM is 21.
 */
public final class CompatibilityReport {

    /** Leading numeric major (Java 9+ uses 21/25; legacy Java 8 uses 1.8). */
    private static final Pattern JAVA_MAJOR = Pattern.compile("^(\\d+)");

    /** Leading {@code x.y} or {@code x.y.z} from e.g. {@code 1.21.4-R0.1-SNAPSHOT}. */
    private static final Pattern MINECRAFT_VERSION = Pattern.compile("^(\\d+\\.\\d+(?:\\.\\d+)?)");

    /**
     * Released versions from the main table of {@code docs/SUPPORT_MATRIX.md}.
     * Pre-release/RC strings in that document are deliberately excluded: the
     * matrix says they must not be used for production support claims.
     */
    private static final Set<String> KNOWN_VERSIONS = Set.of(
            "26.3", "26.2", "26.1.2", "26.1.1",
            "1.21.11", "1.21.10", "1.21.9", "1.21.8", "1.21.7", "1.21.6",
            "1.21.5", "1.21.4", "1.21.3", "1.21.1", "1.21"
    );

    private final String javaVersion;
    private final boolean isFolia;
    private final String minecraftVersion;
    private final boolean supported;

    /** Build a report using the current JVM's {@code java.version} and Folia detection. */
    public CompatibilityReport(String bukkitVersionString) {
        this(System.getProperty("java.version", ""), SchedulerFactory.isFolia(), bukkitVersionString);
    }

    /**
     * Fully injectable constructor for unit tests (no JVM property, no
     * scheduler detection beyond the explicit flag).
     */
    public CompatibilityReport(String javaVersion, boolean isFolia, String minecraftVersion) {
        this.javaVersion = blankTo(javaVersion, "unknown");
        this.isFolia = isFolia;
        this.minecraftVersion = normalizeMinecraftVersion(minecraftVersion);
        this.supported = javaMajor(this.javaVersion) >= 21 && isKnownMinecraftVersion(this.minecraftVersion);
    }

    /** Convenience for the caller that has a {@code Bukkit.getBukkitVersion()} string. */
    public static CompatibilityReport fromBukkitVersion(String bukkitVersionString) {
        return new CompatibilityReport(bukkitVersionString);
    }

    public String javaVersion() {
        return javaVersion;
    }

    public boolean isFolia() {
        return isFolia;
    }

    public String minecraftVersion() {
        return minecraftVersion;
    }

    public boolean supported() {
        return supported;
    }

    /** Best-effort extraction of a matrix-style version string from a Bukkit version. */
    public static String normalizeMinecraftVersion(String raw) {
        if (raw == null || raw.isBlank()) {
            return "unknown";
        }
        Matcher matcher = MINECRAFT_VERSION.matcher(raw.trim());
        return matcher.find() ? matcher.group(1) : raw.trim();
    }

    /** True when the version appears in the released rows of the support matrix. */
    public static boolean isKnownMinecraftVersion(String version) {
        return version != null && KNOWN_VERSIONS.contains(version);
    }

    /** Parse the Java major version, including the legacy {@code 1.8.0_XXX} form. */
    public static int javaMajor(String version) {
        if (version == null || version.isBlank()) {
            return 0;
        }
        String value = version.trim();
        if (value.startsWith("1.")) {
            int end = value.indexOf('.', 2);
            value = end < 0 ? value.substring(2) : value.substring(2, end);
        }
        Matcher matcher = JAVA_MAJOR.matcher(value);
        if (!matcher.find()) {
            return 0;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A one-line, log-safe description. Never includes the API key or config values. */
    public String summary() {
        return "Redstat compatibility: java=" + javaVersion
                + ", minecraft=" + minecraftVersion
                + ", folia=" + isFolia
                + ", supported=" + supported;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
