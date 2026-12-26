package com.g4vrk.react.inference.capture;

import com.g4vrk.react.api.rcp.capture.CaptureListener;
import com.g4vrk.react.api.rcp.capture.CaptureRequest;
import com.g4vrk.react.api.rcp.capture.CaptureSegment;
import com.g4vrk.react.api.rcp.capture.CaptureSubscription;
import com.g4vrk.react.api.rcp.capture.PacketCapture;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.rcp.player.RCPPlayer;
import com.g4vrk.react.inference.config.CaptureConfig;
import java.nio.ByteBuffer;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The only class that touches the capture API of the plugin, so that older plugins never load it.
 */
final class CaptureSubscriber implements CaptureListener {

    private static final long NANOS_PER_UNIT = 100_000L;

    private final CaptureService service;
    private final long subscription;

    private CaptureSubscriber(
            final @NotNull CaptureService service,
            final long subscription
    ) {

        this.service = service;
        this.subscription = subscription;

    }

    /**
     * @return what ends the subscription, or null when the plugin captures nothing for this RCP
     * @throws NoSuchMethodError when the plugin is older than the capture API
     */
    static @Nullable Runnable subscribe(
            final @NotNull RCPEnvironment environment,
            final @NotNull CaptureConfig config,
            final @NotNull CaptureService service,
            final long generation
    ) {

        final PacketCapture capture = environment.capture();
        if (capture == null) {
            return null;
        }
        final CaptureSubscription subscription = capture.subscribe(
                new CaptureRequest(config.mobs(), config.blocks()),
                new CaptureSubscriber(service, generation)
        );
        return subscription::close;

    }

    @Override
    public void onSegment(
            final @NotNull RCPPlayer player,
            final @NotNull CaptureSegment segment
    ) {

        if (!service.current(subscription)) {
            return;
        }
        final ByteBuffer source = segment.data();
        final byte[] data = new byte[source.remaining()];
        source.get(data);
        final long start = segment.start().toNanos() / NANOS_PER_UNIT;
        service.segment(subscription, segment.connection(), player.uniqueId(), new FightBuffer.Segment(
                segment.index(),
                segment.format(),
                start,
                start + segment.duration().toNanos() / NANOS_PER_UNIT,
                segment.ticks(),
                segment.flags(),
                segment.signals(),
                segment.serverProtocol(),
                segment.clientProtocol(),
                data
        ));

    }

    @Override
    public void onEnd(
            final @NotNull UUID player,
            final long connection
    ) {

        service.end(subscription, connection);

    }

}
