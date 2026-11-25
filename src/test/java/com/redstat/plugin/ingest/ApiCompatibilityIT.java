package com.redstat.plugin.ingest;

import com.redstat.plugin.capture.DomainUtil;
import com.redstat.plugin.model.HeartbeatSample;
import com.redstat.plugin.model.RedstatEvent;
import com.redstat.plugin.testutil.WarningCapture;
import com.redstat.plugin.util.TimeUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariables;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real round trip against the web API started by {@code scripts/compat_check.sh}.
 *
 * <p>Skipped unless both {@code REDSTAT_COMPAT_BASE_URL} and
 * {@code REDSTAT_COMPAT_KEY} are present, so ordinary {@code ./gradlew build}
 * never needs a server. Uses the real {@link JdkHttpTransport},
 * {@link IngestClient} and model records; no fake transport and no DB access.
 */
@EnabledIfEnvironmentVariables({
        @EnabledIfEnvironmentVariable(named = "REDSTAT_COMPAT_BASE_URL", matches = ".+"),
        @EnabledIfEnvironmentVariable(named = "REDSTAT_COMPAT_KEY", matches = ".+")
})
class ApiCompatibilityIT {

    private static final String RAW_DOMAIN = "Vote-Site.Example.COM:25565.";
    private static final String NORMALIZED_DOMAIN = "vote-site.example.com";
    private static final String PLAYER_UUID = "00000000-0000-0000-0000-000000000001";
    private static final String JOIN_ID = "compat-join-0001";
    private static final String QUIT_ID = "compat-quit-0001";

    @Test
    void validateSendHeartbeatAndResendAgainstRealBackend() throws IOException {
        String baseUrl = System.getenv("REDSTAT_COMPAT_BASE_URL");
        String key = System.getenv("REDSTAT_COMPAT_KEY");
        assertNotNull(baseUrl);
        assertNotNull(key);

        WarningCapture warnings = new WarningCapture();
        IngestClient client = new IngestClient(baseUrl, key, new JdkHttpTransport(),
                new RetryPolicy(2, 0L), warnings.warnings());

        // 1. GET /v1/ingest/validate with X-API-Key and the {"data":...} envelope.
        IngestClient.ValidationResult validation = client.validateKey();
        assertTrue(validation.success(), "validate failed: " + validation.reason());
        assertEquals("ok", validation.reason());
        assertEquals("Compat server", validation.name());
        assertEquals("minecraft", validation.platform());
        assertEquals("free", validation.plan());
        assertEquals("active", validation.status());
        assertNotNull(validation.serverId());
        assertNotNull(validation.workspaceId());
        assertTrue(validation.limits().containsKey("max_servers"));

        // 2. Join carries a raw vhost from the handshake. The plugin normalizes it
        //    exactly as the capture listener does; the quit deliberately carries
        //    the raw value to confirm the API scopes domain to joins only.
        String normalized = DomainUtil.normalize(RAW_DOMAIN);
        assertEquals(NORMALIZED_DOMAIN, normalized);
        Instant now = Instant.now();
        RedstatEvent join = new RedstatEvent("join", JOIN_ID, PLAYER_UUID,
                "compat-session-1", TimeUtil.toIso(now.minusSeconds(120)),
                normalized, Map.of("via", "compat-it"));
        RedstatEvent quit = new RedstatEvent("quit", QUIT_ID, PLAYER_UUID,
                "compat-session-1", TimeUtil.toIso(now.minusSeconds(60)),
                RAW_DOMAIN, Map.of());

        assertTrue(client.sendEvents(List.of(join, quit)));
        assertEquals("http_202", client.lastResult());

        // 3. POST /v1/ingest/heartbeat once per sample.
        assertTrue(client.sendHeartbeats(List.of(
                new HeartbeatSample(3, TimeUtil.toIso(now.minusSeconds(90))),
                new HeartbeatSample(7, TimeUtil.toIso(now.minusSeconds(30))))));
        assertEquals("http_202", client.lastResult());

        // 4. Resend the same event IDs: the API must dedupe, not create new rows.
        assertTrue(client.sendEvents(List.of(join, quit)));
        assertEquals("http_202", client.lastResult());

        List<String> report = new ArrayList<>(List.of(
                "validate_result=" + validation.reason(),
                "validate_server_id=" + validation.serverId(),
                "validate_workspace_id=" + validation.workspaceId(),
                "validate_name=" + validation.name(),
                "validate_platform=" + validation.platform(),
                "validate_plan=" + validation.plan(),
                "validate_status=" + validation.status(),
                "raw_domain=" + RAW_DOMAIN,
                "normalized_domain=" + normalized,
                "event_ids=" + JOIN_ID + "," + QUIT_ID,
                "heartbeat_counts=3,7",
                "events_first=http_202",
                "events_second=http_202",
                "heartbeats=http_202"
        ));
        String reportPath = System.getenv("REDSTAT_COMPAT_REPORT");
        if (reportPath != null && !reportPath.isBlank()) {
            String content = String.join("\n", report) + "\n";
            assertFalse(content.contains(key), "report must not contain the API key");
            Files.writeString(Path.of(reportPath), content);
        }

        assertFalse(String.join("\n", warnings.messages()).contains(key),
                "warnings must never contain the API key");
    }
}
