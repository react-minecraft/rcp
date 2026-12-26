package com.g4vrk.react.inference.server;

import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.player.RCPPlayer;
import com.g4vrk.react.inference.config.ActionsConfig;
import com.g4vrk.react.inference.link.Credential;
import com.g4vrk.react.inference.model.ModelId;
import com.g4vrk.react.inference.model.RequestDispatcher;
import com.g4vrk.react.inference.model.flower.FlowerModel;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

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
    void relinkReleasesOldClaimsBeforeEncodingForTheNewAccount() {

        final Duration timeout = Duration.ofSeconds(1);
        final ActionsConfig.ReasonSet reasons = new ActionsConfig.ReasonSet("", "", "", "");
        final InferenceServer server = new InferenceServer(NOPLogger.NOP_LOGGER, timeout, timeout, Credential.unsigned("first"), "fp", "1", "2", reasons);
        final RCPEnvironment environment = (RCPEnvironment) Proxy.newProxyInstance(
                RCPEnvironment.class.getClassLoader(),
                new Class<?>[] {RCPEnvironment.class},
                (proxy, method, args) -> method.getName().equals("logger") ? NOPLogger.NOP_LOGGER : null
        );
        final UUID playerId = UUID.randomUUID();
        final RCPPlayer player = (RCPPlayer) Proxy.newProxyInstance(
                RCPPlayer.class.getClassLoader(),
                new Class<?>[] {RCPPlayer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "uniqueId" -> playerId;
                    case "checked" -> true;
                    default -> throw new AssertionError(method.getName());
                }
        );
        final RequestDispatcher dispatcher = new RequestDispatcher(environment, server);
        try {
            final FlowerModel model = new FlowerModel(ModelId.NEURON, dispatcher, 1);
            server.markModelRefreshSuccess(server.requestEpoch(), Set.of(model.id()));
            final RequestDispatcher.Claim claim = dispatcher.tryStart(player, model.id());
            assertNotNull(claim);
            server.use(Credential.unsigned("second"));
            server.markModelRefreshSuccess(server.requestEpoch(), Set.of(model.id()));

            dispatcher.send(player, model, claim, token -> {
                throw new AssertionError("Stale request reached the encoder");
            });
            assertNotNull(dispatcher.tryStart(player, model.id()));
        } finally {
            dispatcher.shutdown();
            server.shutdown();
        }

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
