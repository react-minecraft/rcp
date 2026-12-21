package com.g4vrk.react.inference.server;

import com.g4vrk.react.inference.config.ActionsConfig;
import com.g4vrk.react.inference.model.ModelId;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A selected model must also be enabled on the site on every refresh.
 */
final class ModelFilterTest {

    @Test
    void sendsBothIdentifiersForMixedServerVersions() {

        final Map<ModelId, URI> urls = InferenceServer.modelUrls();
        assertEquals(3, urls.size());
        assertEquals("model-id=neuron&model-family=flower&model-name=baseline", urls.get(ModelId.NEURON).getQuery());
        assertEquals("model-id=layer&model-family=flower&model-name=ultra", urls.get(ModelId.LAYER).getQuery());
        assertEquals("model-id=mind&model-family=vector&model-name=preview", urls.get(ModelId.MIND).getQuery());

    }

    @Test
    void intersectsLocalSelectionWithAccountAccess() {

        final Duration timeout = Duration.ofSeconds(1);
        final ActionsConfig.ReasonSet reasons = new ActionsConfig.ReasonSet("", "", "", "");
        final InferenceServer server = new InferenceServer(NOPLogger.NOP_LOGGER, timeout, timeout, null, "test", "1", "2", reasons, null, ModelId.MIND);
        try {
            final long epoch = server.requestEpoch();
            server.markModelRefreshSuccess(epoch, Set.of(ModelId.NEURON, ModelId.MIND));
            assertEquals(Set.of(ModelId.MIND), server.enabledModels());
            server.updateEnabledModelsIfCurrent(epoch, Set.of(ModelId.LAYER));
            assertEquals(Set.of(), server.enabledModels());
        } finally {
            server.shutdown();
        }

    }

}
