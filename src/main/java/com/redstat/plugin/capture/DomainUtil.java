package com.redstat.plugin.capture;

import java.util.Locale;

/**
 * Normalizes a handshake virtual host into the domain key used by the API.
 *
 * <p>Mirrors {@code app.common.domains.normalize_domain} in the web API: trim,
 * drop any scheme/path/userinfo, extract the hostname (bracketed IPv6 aware),
 * lowercase, strip trailing dots and an optional port, and return {@code null}
 * for blank or invalid input. The final value is sent as the event's
 * {@code domain}; the API normalizes again on ingest, so an IPv6 literal keeps
 * its full address here instead of the API's trailing-{@code :digits} quirk.
 */
public final class DomainUtil {

    private DomainUtil() {
    }

    /** Return the normalized domain, or {@code null} for null/blank/invalid input. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }

        // Drop scheme (urlsplit-style), then path/query/fragment.
        int scheme = value.indexOf("://");
        if (scheme >= 0) {
            value = value.substring(scheme + 3);
        }
        int end = value.length();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                end = i;
                break;
            }
        }
        value = value.substring(0, end);

        // Drop userinfo, if any.
        int at = value.lastIndexOf('@');
        if (at >= 0) {
            value = value.substring(at + 1);
        }
        if (value.isEmpty()) {
            return null;
        }

        String host;
        if (value.startsWith("[")) {
            int close = value.indexOf(']');
            if (close < 0) {
                return null;
            }
            host = value.substring(1, close);
        } else {
            int firstColon = value.indexOf(':');
            int lastColon = value.lastIndexOf(':');
            if (firstColon >= 0 && firstColon != lastColon) {
                // Unbracketed IPv6-ish literal: keep the whole address.
                host = value;
            } else if (lastColon > 0) {
                // host:port (the port may carry a trailing dot: "host:25565.").
                host = value.substring(0, lastColon);
            } else {
                host = value;
            }
        }

        host = host.trim().toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty()) {
            return null;
        }
        for (int i = 0; i < host.length(); i++) {
            if (Character.isWhitespace(host.charAt(i))) {
                return null;
            }
        }
        return host;
    }
}
