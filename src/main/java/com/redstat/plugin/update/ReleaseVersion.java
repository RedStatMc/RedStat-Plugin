package com.redstat.plugin.update;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A small SemVer-style version used to compare release tags with the installed
 * plugin version. Leading {@code v}/{@code V}, build metadata and a common
 * pre-release suffix are supported.
 */
public final class ReleaseVersion implements Comparable<ReleaseVersion> {

    private final String coreText;
    private final List<BigInteger> core;
    private final List<String> prerelease;
    private final String normalized;

    private ReleaseVersion(String coreText, List<BigInteger> core, List<String> prerelease) {
        this.coreText = coreText;
        this.core = List.copyOf(core);
        this.prerelease = List.copyOf(prerelease);
        this.normalized = coreText + (prerelease.isEmpty() ? "" : "-" + String.join(".", prerelease));
    }

    /** Parse a tag such as {@code v1.3.0} or a version such as {@code 1.3.0-beta.1}. */
    public static ReleaseVersion parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("version is missing");
        }
        String value = raw.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1);
        }
        int build = value.indexOf('+');
        if (build >= 0) {
            value = value.substring(0, build);
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("version is empty");
        }

        String coreText = value;
        String prereleaseText = "";
        int dash = value.indexOf('-');
        if (dash >= 0) {
            coreText = value.substring(0, dash);
            prereleaseText = value.substring(dash + 1);
            if (prereleaseText.isEmpty()) {
                throw new IllegalArgumentException("version has an empty pre-release suffix");
            }
        }
        if (coreText.isEmpty()) {
            throw new IllegalArgumentException("version has no numeric core");
        }

        List<BigInteger> numbers = new ArrayList<>();
        for (String part : coreText.split("\\.", -1)) {
            if (!part.matches("\\d+")) {
                throw new IllegalArgumentException("version core contains a non-numeric part");
            }
            numbers.add(new BigInteger(part));
        }

        List<String> identifiers = new ArrayList<>();
        if (!prereleaseText.isEmpty()) {
            for (String part : prereleaseText.split("\\.", -1)) {
                if (part.isEmpty() || !part.matches("[0-9A-Za-z-]+")) {
                    throw new IllegalArgumentException("version has an invalid pre-release suffix");
                }
                identifiers.add(part);
            }
        }
        return new ReleaseVersion(coreText.toLowerCase(Locale.ROOT), numbers, identifiers);
    }

    /** The version without a leading {@code v} and without build metadata. */
    public String normalized() {
        return normalized;
    }

    public boolean isPrerelease() {
        return !prerelease.isEmpty();
    }

    @Override
    public int compareTo(ReleaseVersion other) {
        int length = Math.max(core.size(), other.core.size());
        for (int i = 0; i < length; i++) {
            BigInteger left = i < core.size() ? core.get(i) : BigInteger.ZERO;
            BigInteger right = i < other.core.size() ? other.core.get(i) : BigInteger.ZERO;
            int compared = left.compareTo(right);
            if (compared != 0) {
                return compared;
            }
        }

        if (prerelease.isEmpty() && other.prerelease.isEmpty()) {
            return 0;
        }
        if (prerelease.isEmpty()) {
            return 1;
        }
        if (other.prerelease.isEmpty()) {
            return -1;
        }

        int preLength = Math.max(prerelease.size(), other.prerelease.size());
        for (int i = 0; i < preLength; i++) {
            if (i >= prerelease.size()) {
                return -1;
            }
            if (i >= other.prerelease.size()) {
                return 1;
            }
            String left = prerelease.get(i);
            String right = other.prerelease.get(i);
            boolean leftNumber = left.matches("\\d+");
            boolean rightNumber = right.matches("\\d+");
            if (leftNumber && rightNumber) {
                int compared = new BigInteger(left).compareTo(new BigInteger(right));
                if (compared != 0) {
                    return compared;
                }
            } else if (leftNumber != rightNumber) {
                return leftNumber ? -1 : 1;
            } else {
                int compared = left.compareToIgnoreCase(right);
                if (compared != 0) {
                    return compared;
                }
            }
        }
        return 0;
    }

    @Override
    public boolean equals(Object object) {
        return object instanceof ReleaseVersion other && normalized.equals(other.normalized);
    }

    @Override
    public int hashCode() {
        return Objects.hash(normalized);
    }

    @Override
    public String toString() {
        return normalized;
    }
}
