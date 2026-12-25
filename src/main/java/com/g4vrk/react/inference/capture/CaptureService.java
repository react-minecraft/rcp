package com.g4vrk.react.inference.capture;

import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.inference.config.CaptureConfig;
import com.g4vrk.react.inference.server.InferenceServer;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import com.g4vrk.schedula.task.TickSchedule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Subscribes to the packet capture of the React plugin and sends the fights to the site.
 *
 * <p>{@link #reload(CaptureConfig)} and {@link #shutdown()} run on the server thread. Fight and queue state
 * belongs to one capture thread, which the plugin callbacks hand their segments to. Nothing is created while
 * the capture is off, and no type of the capture API is loaded on a plugin that lacks it.</p>
 */
public final class CaptureService {

    private final RCPEnvironment environment;
    private final Supplier<InferenceServer> server;
    private final Logger logger;
    private final Map<Long, FightBuffer> fights = new HashMap<>();

    private @Nullable ScheduledThreadPoolExecutor worker;
    private @Nullable BatchSender sender;
    private @Nullable Runnable unsubscribe;
    private @Nullable CaptureConfig active;
    private boolean unsupported;

    public CaptureService(
            final @NotNull RCPEnvironment environment,
            final @NotNull Supplier<InferenceServer> server
    ) {

        this.environment = environment;
        this.server = server;
        this.logger = environment.logger();

    }

    /**
     * Applies the settings, subscribing again when they changed or the site stopped the capture.
     *
     * @param config the settings of {@code capture.yml}
     */
    public void reload(final @NotNull CaptureConfig config) {

        if (!config.enabled()) {
            detach();
            if (worker != null) {
                worker.execute(this::discard);
            }
            return;
        }
        if (config.equals(active)) {
            return;
        }
        detach();
        start();
        /*
         * The old subscription ends without telling which connections are gone, so nothing of it is kept.
         */
        worker.execute(() -> {
            discard();
            sender.resume();
        });
        try {
            unsubscribe = CaptureSubscriber.subscribe(environment, config, this);
            active = unsubscribe == null ? null : config;
        } catch (final NoSuchMethodError | NoClassDefFoundError legacy) {
            if (!unsupported) {
                unsupported = true;
                logger.warn("Fight capture needs a newer React plugin and stays off");
            }
        }

    }

    public void shutdown() {

        detach();
        if (worker != null) {
            worker.shutdownNow();
        }

    }

    void segment(
            final long connection,
            final @NotNull UUID player,
            final FightBuffer.@NotNull Segment segment
    ) {

        worker.execute(() -> fights.computeIfAbsent(
                connection,
                ignored -> new FightBuffer(batch -> sender.offer(connection, player, batch))
        ).add(segment));

    }

    void end(final long connection) {

        worker.execute(() -> {
            final FightBuffer fight = fights.remove(connection);
            if (fight != null) {
                fight.end();
            }
            sender.end(connection);
        });

    }

    private void start() {

        if (worker != null) {
            return;
        }
        final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> {
            final Thread thread = new Thread(task, "react-rcp-capture");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.DiscardPolicy());
        sender = new BatchSender(
                logger,
                this::send,
                new BatchSender.Clock() {

                    @Override
                    public long nanos() {

                        return System.nanoTime();

                    }

                    @Override
                    public void schedule(
                            final @NotNull Runnable task,
                            final long delayNanos
                    ) {

                        executor.schedule(task, delayNanos, TimeUnit.NANOSECONDS);

                    }

                },
                () -> environment.scheduler().schedule(this::detach, TickSchedule.instant())
        );
        worker = executor;

    }

    private void detach() {

        final Runnable current = unsubscribe;
        unsubscribe = null;
        active = null;
        if (current != null) {
            current.run();
        }

    }

    private void discard() {

        fights.clear();
        sender.clear();

    }

    /**
     * @return the answer of the site, or null while the server is not linked
     */
    private @Nullable CompletableFuture<BatchSender.Reply> send(final byte @NotNull [] body) {

        final InferenceServer current = server.get();
        return current.isLinked() ? current.sendEvents(body).thenApply(CaptureService::reply) : null;

    }

    private static BatchSender.@NotNull Reply reply(final @NotNull HttpResponse<byte[]> response) {

        return new BatchSender.Reply(
                response.statusCode(),
                response.headers().firstValue("Retry-After").orElse(null),
                response.body()
        );

    }

}
