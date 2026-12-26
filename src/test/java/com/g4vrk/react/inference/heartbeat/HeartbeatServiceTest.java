package com.g4vrk.react.inference.heartbeat;

import com.g4vrk.react.inference.config.ActionsConfig;
import com.g4vrk.react.inference.link.Credential;
import com.g4vrk.react.inference.server.InferenceServer;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Heartbeat responses can request updates only for the link that sent the request.
 */
final class HeartbeatServiceTest {

    @Test
    void relinkingInvalidatesOutstandingHeartbeatAnswers() {

        final Duration timeout = Duration.ofSeconds(1);
        final ActionsConfig.ReasonSet reasons = new ActionsConfig.ReasonSet("", "", "", "");
        final InferenceServer server = new InferenceServer(NOPLogger.NOP_LOGGER, timeout, timeout, Credential.unsigned("first"), "fp", "1", "2", reasons);
        try {
            final long epoch = server.requestEpoch();
            assertTrue(HeartbeatService.sameLink(server, server, epoch));
            server.use(Credential.unsigned("second"));
            assertFalse(HeartbeatService.sameLink(server, server, epoch));
            assertTrue(HeartbeatService.sameLink(server, server, server.requestEpoch()));
        } finally {
            server.shutdown();
        }
        assertFalse(HeartbeatService.sameLink(server, server, server.requestEpoch()));

    }

}
