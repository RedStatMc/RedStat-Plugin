package com.redstat.plugin.update;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

/**
 * Streams a release asset to disk with a hard size cap. Redirects are followed
 * because GitHub download URLs redirect to a signed asset host; unlike ingest
 * requests, no API key is attached to this client at all.
 */
public final class JdkReleaseDownloader implements ReleaseDownloader {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(2);

    private final HttpClient client;
    private final String userAgent;

    public JdkReleaseDownloader(String userAgent) {
        this(HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(CONNECT_TIMEOUT)
                .build(), userAgent);
    }

    /** Testable constructor; production code uses the default client. */
    public JdkReleaseDownloader(HttpClient client, String userAgent) {
        this.client = client;
        this.userAgent = userAgent == null || userAgent.isBlank()
                ? "Redstat-Plugin" : userAgent.trim();
    }

    @Override
    public void download(URI source, Path destination, long maxBytes) throws UpdateException {
        if (source == null || !"https".equalsIgnoreCase(source.getScheme())) {
            throw new UpdateException("The release asset URL is not HTTPS; refusing to download it.");
        }
        if (destination == null) {
            throw new UpdateException("No download destination was provided.");
        }

        HttpRequest request = HttpRequest.newBuilder(source)
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept", "application/octet-stream")
                .GET()
                .build();

        try {
            var response = client.send(request, BodyHandlers.ofInputStream());
            try (InputStream input = response.body()) {
                if (response.statusCode() != 200) {
                    throw new UpdateException("The release asset download returned HTTP "
                            + response.statusCode() + ".");
                }
                long contentLength = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
                if (contentLength > maxBytes) {
                    throw new UpdateException("The release asset is larger than the "
                            + maxBytes + "-byte safety limit.");
                }

                Path parent = destination.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                long total = 0L;
                byte[] buffer = new byte[8192];
                try (OutputStream output = Files.newOutputStream(destination,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE)) {
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > maxBytes) {
                            throw new UpdateException("The release asset is larger than the "
                                    + maxBytes + "-byte safety limit.");
                        }
                        output.write(buffer, 0, read);
                    }
                }
                if (total == 0L) {
                    throw new UpdateException("The release asset download was empty.");
                }
            }
        } catch (UpdateException e) {
            deleteQuietly(destination);
            throw e;
        } catch (IOException e) {
            deleteQuietly(destination);
            throw new UpdateException("The release asset could not be downloaded ("
                    + e.getClass().getSimpleName() + ").", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            deleteQuietly(destination);
            throw new UpdateException("The release asset download was interrupted.", e);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            if (path != null) {
                Files.deleteIfExists(path);
            }
        } catch (IOException ignored) {
            // Best effort: the updater also deletes its temporary file.
        }
    }
}
