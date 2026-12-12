package com.redstat.plugin.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.redstat.plugin.ingest.HttpTransport;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reads the latest stable release from the official plugin repository using
 * the unauthenticated GitHub REST API. Only public release metadata is read;
 * no RedStat API key or player data is ever sent to GitHub.
 */
public final class GitHubReleaseClient implements ReleaseProvider {

    /** Official plugin repository. The owner and name are intentionally fixed. */
    public static final String REPOSITORY = "RedStatMc/RedStat-Plugin";

    /** Latest published, non-draft, non-prerelease release. */
    public static final URI LATEST_RELEASE_URI =
            URI.create("https://api.github.com/repos/" + REPOSITORY + "/releases/latest");

    private final HttpTransport transport;
    private final String userAgent;

    public GitHubReleaseClient(HttpTransport transport, String userAgent) {
        this.transport = transport;
        this.userAgent = userAgent == null || userAgent.isBlank()
                ? "Redstat-Plugin" : userAgent.trim();
    }

    @Override
    public ReleaseInfo fetchLatest() throws UpdateException {
        Map<String, String> headers = Map.of(
                "Accept", "application/vnd.github+json",
                "X-GitHub-Api-Version", "2022-11-28",
                "User-Agent", userAgent);

        HttpTransport.HttpResponse response;
        try {
            response = transport.send("GET", LATEST_RELEASE_URI, headers, null);
        } catch (IOException | RuntimeException e) {
            throw new UpdateException(
                    "Could not reach GitHub to check for updates. Check the server's network connection and try again.",
                    e);
        }

        int status = response.status();
        if (status == 404) {
            throw new UpdateException("No published Redstat release was found for "
                    + REPOSITORY + " (HTTP 404). The repository may be private or have no releases yet.");
        }
        if (status == 403 || status == 429) {
            throw new UpdateException("GitHub refused the release check (HTTP " + status
                    + "). This is usually a rate limit; try again later.");
        }
        if (status >= 500) {
            throw new UpdateException("GitHub is temporarily unavailable (HTTP " + status
                    + "); try again later.");
        }
        if (status != 200) {
            throw new UpdateException("GitHub returned HTTP " + status
                    + " while checking for updates.");
        }
        return parse(response.body());
    }

    private static ReleaseInfo parse(String body) throws UpdateException {
        if (body == null || body.isBlank()) {
            throw new UpdateException("GitHub returned an empty release response.");
        }
        try {
            JsonElement rootElement = JsonParser.parseString(body);
            if (!rootElement.isJsonObject()) {
                throw new UpdateException("GitHub returned an unexpected release response.");
            }
            JsonObject root = rootElement.getAsJsonObject();
            String tag = string(root, "tag_name");
            if (tag == null || tag.isBlank()) {
                throw new UpdateException("The latest GitHub release has no version tag.");
            }
            tag = tag.trim();

            List<ReleaseAsset> assets = new ArrayList<>();
            JsonElement assetsElement = root.get("assets");
            if (assetsElement != null && assetsElement.isJsonArray()) {
                JsonArray array = assetsElement.getAsJsonArray();
                for (JsonElement element : array) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject asset = element.getAsJsonObject();
                    String name = string(asset, "name");
                    String url = string(asset, "browser_download_url");
                    if (name == null || name.isBlank() || url == null || url.isBlank()) {
                        continue;
                    }
                    URI downloadUrl;
                    try {
                        downloadUrl = URI.create(url.trim());
                    } catch (IllegalArgumentException ignored) {
                        continue;
                    }
                    long size = number(asset, "size");
                    String digest = string(asset, "digest");
                    assets.add(new ReleaseAsset(name.trim(), downloadUrl, size, digest));
                }
            }

            return new ReleaseInfo(
                    tag,
                    string(root, "name"),
                    string(root, "html_url"),
                    bool(root, "draft"),
                    bool(root, "prerelease"),
                    assets);
        } catch (UpdateException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new UpdateException("GitHub returned an unexpected release response.", e);
        }
    }

    private static String string(JsonObject object, String field) {
        JsonElement element = object.get(field);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : null;
    }

    private static boolean bool(JsonObject object, String field) {
        JsonElement element = object.get(field);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean();
    }

    private static long number(JsonObject object, String field) {
        JsonElement element = object.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            return -1L;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException ignored) {
            return -1L;
        }
    }
}
