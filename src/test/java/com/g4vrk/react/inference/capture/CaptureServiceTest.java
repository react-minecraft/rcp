package com.g4vrk.react.inference.capture;

import com.g4vrk.react.api.rcp.capture.CaptureListener;
import com.g4vrk.react.api.rcp.capture.CaptureRequest;
import com.g4vrk.react.api.rcp.capture.CaptureSegment;
import com.g4vrk.react.api.rcp.capture.CaptureSubscription;
import com.g4vrk.react.api.rcp.capture.PacketCapture;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.player.RCPPlayer;
import com.g4vrk.react.inference.config.CaptureConfig;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Subscribing to the plugin: off by default, resubscribed on a changed setting, silent on an older plugin.
 */
final class CaptureServiceTest {

    private static final CaptureConfig ENABLED = new CaptureConfig(true, false, true);

    private final List<String> warnings = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private final List<CaptureListener> listeners = new ArrayList<>();

    private final Logger logger = proxy(Logger.class, (method, arguments) -> {
        if (method.equals("warn")) {
            warnings.add((String) arguments[0]);
        }
        return null;
    });

    @Test
    void doesNotTouchThePluginWhileDisabled() {

        final CaptureService service = service(true);

        service.reload(CaptureConfig.DISABLED);
        service.shutdown();

        assertEquals(List.of(), calls);

    }

    @Test
    void resubscribesOnlyWhenTheSettingsChange() {

        final CaptureService service = service(false);

        service.reload(ENABLED);
        service.reload(ENABLED);
        service.reload(new CaptureConfig(true, true, true));
        service.reload(CaptureConfig.DISABLED);
        service.shutdown();

        assertEquals(List.of("subscribe", "close", "subscribe", "close"), calls);

    }

    @Test
    void callbacksFromAClosedSubscriptionIgnoreThePlayerEvenAfterReenabling() {

        final CaptureService service = service(false);
        final RCPPlayer player = proxy(RCPPlayer.class, (method, arguments) -> {
            calls.add(method);
            return new UUID(0L, 1L);
        });
        final CaptureSegment segment = new CaptureSegment(1L, 0, 1, Duration.ZERO, Duration.ofSeconds(1L), 20, CaptureSegment.ATTACK, 0L, 754, 754, ByteBuffer.allocate(0));

        try {
            service.reload(ENABLED);
            service.reload(CaptureConfig.DISABLED);
            listeners.get(0).onSegment(player, segment);
            service.reload(ENABLED);
            listeners.get(0).onSegment(player, segment);
            listeners.get(1).onSegment(player, segment);
        } finally {
            service.shutdown();
        }

        assertEquals(List.of("subscribe", "close", "subscribe", "uniqueId", "close"), calls);

    }

    @Test
    void anOlderPluginIsReportedOnce() {

        final CaptureService service = service(true);

        service.reload(ENABLED);
        service.reload(ENABLED);
        service.shutdown();

        assertEquals(1, warnings.size());

    }

    private @NotNull CaptureService service(final boolean legacy) {

        final PacketCapture capture = proxy(PacketCapture.class, (method, arguments) -> {
            calls.add("subscribe");
            listeners.add((CaptureListener) arguments[1]);
            final CaptureRequest request = (CaptureRequest) arguments[0];
            assertEquals(true, request.blocks());
            return proxy(CaptureSubscription.class, (name, ignored) -> {
                calls.add(name);
                return null;
            });
        });
        final RCPEnvironment environment = proxy(RCPEnvironment.class, (method, arguments) -> {
            if (method.equals("logger")) {
                return logger;
            }
            if (legacy) {
                throw new NoSuchMethodError(method);
            }
            return capture;
        });
        return new CaptureService(environment, () -> null);

    }

    private static <T> @NotNull T proxy(
            final @NotNull Class<T> type,
            final @NotNull BiFunction<String, Object[], Object> handler
    ) {

        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (self, method, arguments) -> handler.apply(method.getName(), arguments)
        ));

    }

}
