package com.redstat.plugin.update;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubReleaseClientTest {

    private static GitHubReleaseClient client(ScriptedTransport transport) {
        return new GitHubReleaseClient(transport, "Redstat-Plugin/1.2.7 (+test)");
    }

    @Test
    void readsLatestReleaseAssetsAndSendsGitHubHeaders() throws Exception {
        ScriptedTransport transport = new ScriptedTransport().respond(
                new com.redstat.plugin.ingest.HttpTransport.HttpResponse(200, """
                        {
                          "tag_name": "v1.3.0",
                          "name": "Redstat 1.3.0",
                          "html_url": "https://github.com/RedStatMc/RedStat-Plugin/releases/tag/v1.3.0",
                          "draft": false,
                          "prerelease": false,
                          "assets": [
                            {"name": "redstat-1.3.0-all.jar",
                             "browser_download_url": "https://github.com/RedStatMc/RedStat-Plugin/releases/download/v1.3.0/redstat-1.3.0-all.jar",
                             "size": 456789,
                             "digest": "sha256:abc"},
                            {"name": "redstat-1.3.0-sources.jar",
                             "browser_download_url": "https://github.com/example/sources.jar",
                             "size": 12}
                          ]
                        }
                        """));

        ReleaseInfo release = client(transport).fetchLatest();

        assertEquals("v1.3.0", release.tagName());
        assertEquals("Redstat 1.3.0", release.name());
        assertFalse(release.draft());
        assertFalse(release.prerelease());
        assertEquals(2, release.assets().size());
        assertEquals("redstat-1.3.0-all.jar", release.assets().get(0).name());
        assertEquals(456789L, release.assets().get(0).size());
        assertEquals("sha256:abc", release.assets().get(0).digest());
        assertEquals(URI.create("https://github.com/RedStatMc/RedStat-Plugin/releases/download/v1.3.0/redstat-1.3.0-all.jar"),
                release.assets().get(0).downloadUrl());

        ScriptedTransport.Request request = transport.request(0);
        assertEquals("GET", request.method());
        assertEquals(GitHubReleaseClient.LATEST_RELEASE_URI, request.url());
        assertEquals("application/vnd.github+json", request.headers().get("Accept"));
        assertEquals("2022-11-28", request.headers().get("X-GitHub-Api-Version"));
        assertEquals("Redstat-Plugin/1.2.7 (+test)", request.headers().get("User-Agent"));
        assertFalse(request.headers().containsKey("Authorization"),
                "the unauthenticated check must not send credentials");
    }

    @Test
    void missingReleaseIsReportedClearly() {
        ScriptedTransport transport = new ScriptedTransport().respond(
                new com.redstat.plugin.ingest.HttpTransport.HttpResponse(404, "{}"));

        UpdateException error = assertThrows(UpdateException.class,
                () -> client(transport).fetchLatest());

        assertTrue(error.getMessage().contains("404"));
        assertTrue(error.getMessage().contains(GitHubReleaseClient.REPOSITORY));
    }

    @Test
    void rateLimitAndServerErrorsAreClassified() {
        UpdateException rateLimited = assertThrows(UpdateException.class,
                () -> client(new ScriptedTransport().respond(
                        new com.redstat.plugin.ingest.HttpTransport.HttpResponse(403, "{}")))
                        .fetchLatest());
        assertTrue(rateLimited.getMessage().contains("rate limit"));

        UpdateException unavailable = assertThrows(UpdateException.class,
                () -> client(new ScriptedTransport().respond(
                        new com.redstat.plugin.ingest.HttpTransport.HttpResponse(503, "{}")))
                        .fetchLatest());
        assertTrue(unavailable.getMessage().contains("temporarily unavailable"));
    }

    @Test
    void networkFailureNeverEscapesAsAnIoException() {
        UpdateException error = assertThrows(UpdateException.class,
                () -> client(new ScriptedTransport().fail(new IOException("offline")))
                        .fetchLatest());

        assertTrue(error.getMessage().contains("Could not reach GitHub"));
    }

    @Test
    void malformedResponsesAreRejected() {
        UpdateException malformed = assertThrows(UpdateException.class,
                () -> client(new ScriptedTransport().respond(
                        new com.redstat.plugin.ingest.HttpTransport.HttpResponse(200, "not json")))
                        .fetchLatest());
        assertTrue(malformed.getMessage().contains("unexpected"));

        UpdateException noTag = assertThrows(UpdateException.class,
                () -> client(new ScriptedTransport().respond(
                        new com.redstat.plugin.ingest.HttpTransport.HttpResponse(200, "{\"assets\":[]}")))
                        .fetchLatest());
        assertTrue(noTag.getMessage().contains("version tag"));
    }
}
