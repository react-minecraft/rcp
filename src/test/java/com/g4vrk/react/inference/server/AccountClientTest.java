package com.g4vrk.react.inference.server;

import com.g4vrk.react.inference.config.ActionsConfig;
import com.g4vrk.react.inference.json.InferenceJsonCodec;
import com.g4vrk.react.inference.link.Credential;
import com.g4vrk.react.inference.model.ModelId;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies device-link polling bounds, transient error retry rules, and referral token payloads.
 */
final class AccountClientTest {

    private static final ActionsConfig.ReasonSet REASONS = new ActionsConfig.ReasonSet(
            "not-linked",
            "replaced",
            "expired",
            "http"
    );

    @Test
    void onlyAnAuthorizationFailureForTheCurrentLinkClearsModels() {

        final Duration timeout = Duration.ofSeconds(1);
        final InferenceServer server = new InferenceServer(NOPLogger.NOP_LOGGER, timeout, timeout, null, "fp", "1", "2", REASONS);
        try {
            final long previous = server.requestEpoch();
            server.use(Credential.unsigned("test"));
            final long current = server.requestEpoch();
            final Set<ModelId> models = Set.of(ModelId.MIND);
            server.markModelRefreshSuccess(current, models);

            server.account().handleCheckStatus(previous, 401);
            server.account().handleCheckStatus(current, 503);
            assertEquals(models, server.enabledModels());

            server.account().handleCheckStatus(current, 403);
            assertTrue(server.enabledModels().isEmpty());
            server.markModelRefreshSuccess(current, models);
            server.account().handleCheckStatus(current, 401);
            assertTrue(server.enabledModels().isEmpty());
        } finally {
            server.shutdown();
        }

    }

    @Test
    void clampsPollIntervalAndExpiresIn() {

        assertEquals(1L, AccountClient.clampInterval(-5L));
        assertEquals(1L, AccountClient.clampInterval(0L));
        assertEquals(15L, AccountClient.clampInterval(15L));
        assertEquals(30L, AccountClient.clampInterval(300L));
        assertEquals(30L, AccountClient.clampInterval(Long.MAX_VALUE));

        assertEquals(1L, AccountClient.clampExpiresIn(0L));
        assertEquals(600L, AccountClient.clampExpiresIn(600L));
        assertEquals(3600L, AccountClient.clampExpiresIn(999_999L));

    }

    @Test
    void retriesTransient429And5xxUpToLimit() {

        assertTrue(AccountClient.isRetryablePollStatus(429));
        assertTrue(AccountClient.isRetryablePollStatus(500));
        assertTrue(AccountClient.isRetryablePollStatus(503));
        assertFalse(AccountClient.isRetryablePollStatus(400));
        assertFalse(AccountClient.isRetryablePollStatus(404));

        assertEquals(6L, AccountClient.retryDelaySeconds(429, 3L, 0));
        assertEquals(30L, AccountClient.retryDelaySeconds(429, 20L, 1));
        assertEquals(3L, AccountClient.retryDelaySeconds(503, 3L, 2));
        assertEquals(-1L, AccountClient.retryDelaySeconds(503, 3L, 3));
        assertEquals(-1L, AccountClient.retryDelaySeconds(400, 3L, 0));

    }

    @Test
    void includesNormalizedReferralTokenInConnectAndDevicePayloadsOnlyWhenNonBlank() {

        final InferenceServer withTokenServer = new InferenceServer(
                NOPLogger.NOP_LOGGER,
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                null,
                "fp_test",
                "1.0.0",
                "2.0.0",
                REASONS,
                "  origin_token_abc12345  "
        );
        try {
            final AccountClient client = withTokenServer.account();
            final Map<String, Object> connectPayload = client.connectPayload("code_123", "pub_key");
            assertEquals(
                    List.of("code", "fingerprint", "public_key", "referral_token"),
                    List.copyOf(connectPayload.keySet())
            );
            assertEquals("origin_token_abc12345", connectPayload.get("referral_token"));
            final String connectJson = InferenceJsonCodec.writeObject(connectPayload);
            assertEquals("origin_token_abc12345", InferenceJsonCodec.readObject(connectJson).get("referral_token"));

            final Map<String, Object> devicePayload = client.devicePayload();
            assertEquals(List.of("fingerprint", "referral_token"), List.copyOf(devicePayload.keySet()));
            assertEquals("origin_token_abc12345", devicePayload.get("referral_token"));
            final String deviceJson = InferenceJsonCodec.writeObject(devicePayload);
            assertEquals("origin_token_abc12345", InferenceJsonCodec.readObject(deviceJson).get("referral_token"));
        } finally {
            withTokenServer.shutdown();
        }

        for (final String blankOrNull : new String[] {null, "", "   "}) {
            final InferenceServer server = new InferenceServer(
                    NOPLogger.NOP_LOGGER,
                    Duration.ofSeconds(1),
                    Duration.ofSeconds(5),
                    null,
                    "fp_test",
                    "1.0.0",
                    "2.0.0",
                    REASONS,
                    blankOrNull
            );
            try {
                final AccountClient client = server.account();
                final Map<String, Object> connectPayload = client.connectPayload("code_123", "pub_key");
                assertEquals(List.of("code", "fingerprint", "public_key"), List.copyOf(connectPayload.keySet()));
                assertFalse(connectPayload.containsKey("referral_token"));
                assertFalse(InferenceJsonCodec.writeObject(connectPayload).contains("referral_token"));

                final Map<String, Object> devicePayload = client.devicePayload();
                assertEquals(List.of("fingerprint"), List.copyOf(devicePayload.keySet()));
                assertFalse(devicePayload.containsKey("referral_token"));
                assertFalse(InferenceJsonCodec.writeObject(devicePayload).contains("referral_token"));
            } finally {
                server.shutdown();
            }
        }

    }

    @Test
    void eightArgumentServerConstructorOmitsReferralToken() {

        final InferenceServer server = new InferenceServer(
                NOPLogger.NOP_LOGGER,
                Duration.ofSeconds(1),
                Duration.ofSeconds(5),
                null,
                "fp_test",
                "1.0.0",
                "2.0.0",
                REASONS
        );
        try {
            final Map<String, Object> devicePayload = server.account().devicePayload();
            assertEquals(List.of("fingerprint"), List.copyOf(devicePayload.keySet()));
            assertFalse(devicePayload.containsKey("referral_token"));
        } finally {
            server.shutdown();
        }

    }

    @Test
    void readsUpdateAndNeedIconFromTheHeartbeatAnswer() {

        final AccountClient.HeartbeatResult both = AccountClient.heartbeatResult(
                200,
                "{\"update\":true,\"need_icon\":true,\"x\":1}"
        );
        assertTrue(both.accepted());
        assertTrue(both.update());
        assertTrue(both.needIcon());

        assertFalse(AccountClient.heartbeatResult(200, "{}").update());
        assertFalse(AccountClient.heartbeatResult(200, "{\"update\":\"yes\"}").update());
        assertFalse(AccountClient.heartbeatResult(200, "").update());
        assertFalse(AccountClient.heartbeatResult(200, "not json").update());
        assertFalse(AccountClient.heartbeatResult(500, "{\"update\":true}").update());
        assertFalse(AccountClient.heartbeatResult(500, "{\"update\":true}").accepted());

    }

}
