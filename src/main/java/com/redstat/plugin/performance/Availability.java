package com.redstat.plugin.performance;

import java.util.LinkedHashMap;
import java.util.Map;

/** Shared, key-free availability metadata for performance payload sections. */
public final class Availability {

    private Availability() {
    }

    /** A section that could not be collected: the reason is a token, never user data. */
    public static Map<String, Object> unavailable(String reason) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", false);
        if (reason != null && !reason.isBlank()) {
            result.put("reason", reason);
        }
        return result;
    }

    /** A successfully collected section. */
    public static Map<String, Object> available() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", true);
        return result;
    }

    /** Compact status entry used by the payload's top-level availability map. */
    public static Map<String, Object> status(Map<String, Object> section) {
        if (section == null) {
            return unavailable("not_collected");
        }
        boolean ok = Boolean.TRUE.equals(section.get("available"));
        if (ok) {
            return available();
        }
        Object reason = section.get("reason");
        return unavailable(reason == null ? "unavailable" : String.valueOf(reason));
    }

    /** True when the given section reported at least one real value. */
    public static boolean isAvailable(Map<String, Object> section) {
        return section != null && Boolean.TRUE.equals(section.get("available"));
    }
}
