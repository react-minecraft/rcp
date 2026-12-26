package com.g4vrk.react.inference.heartbeat;

import com.g4vrk.react.api.platform.ServerSnapshot;
import com.g4vrk.react.api.rcp.environment.RCPEnvironment;
import com.g4vrk.react.api.update.UpdateControl;
import com.g4vrk.react.api.update.UpdatePhase;
import com.g4vrk.react.inference.server.AccountClient;
import com.g4vrk.react.inference.server.InferenceServer;
import com.g4vrk.schedula.task.Task;
import com.g4vrk.schedula.task.TickSchedule;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Tells the site once a minute whether the server is up and what it looks like: players, MOTD, icon, TPS,
 * MSPT, memory, CPU and the state of the remote update. When the site answers with {@code "update": true}
 * and {@code remote-update} is on, the plugin is asked to stage the latest releases; nothing is loaded
 * until the next restart.
 *
 * <p>The state is read on the global server thread; the icon is read and the request is sent off it.
 * After failed beats the next ones are skipped, 1, 3, 7 and then 10 at a time, and only one warning is
 * logged per outage.</p>
 */
public final class HeartbeatService {

    private static final Duration FIRST_DELAY = Duration.ofSeconds(5L);
    private static final Duration PERIOD = Duration.ofSeconds(60L);
    private static final int MAX_SKIPPED_BEATS = 10;
    private static final int WARN_AFTER_FAILURES = 3;

    private final RCPEnvironment environment;
    private final Supplier<InferenceServer> server;
    private final Logger logger;
    private final HeartbeatPayload payload;
    private final ServerIcon icon;
    private final AtomicBoolean inFlight = new AtomicBoolean();
    private final AtomicInteger failures = new AtomicInteger();
    private final AtomicInteger skipped = new AtomicInteger();

    private volatile @Nullable String sentIconSha;
    private volatile boolean remoteUpdate;
    private volatile boolean closed;
    private boolean unsupported;
    private volatile @Nullable Task task;

    public HeartbeatService(
            final @NotNull RCPEnvironment environment,
            final @NotNull Supplier<InferenceServer> server
    ) {

        this.environment = environment;
        this.server = server;
        this.logger = environment.logger();
        this.payload = new HeartbeatPayload(
                environment.platform().platformName(),
                environment.platform().pluginVersion(),
                environment.metadata().version()
        );
        this.icon = new ServerIcon(Path.of("server-icon.png"));

    }

    /**
     * Starts or stops the beats to match {@code connection.yml}.
     *
     * @param enabled      whether heartbeats are sent
     * @param remoteUpdate whether the site may ask for an update
     */
    public synchronized void reload(
            final boolean enabled,
            final boolean remoteUpdate
    ) {

        this.remoteUpdate = remoteUpdate;
        if (closed || unsupported) {
            return;
        }
        if (enabled && task == null) {
            task = environment.scheduler().schedule(this::beat, TickSchedule.repeating(FIRST_DELAY, PERIOD));
        } else if (!enabled && task != null) {
            task.cancel();
            task = null;
        }

    }

    public synchronized void shutdown() {

        closed = true;
        if (task != null) {
            task.cancel();
            task = null;
        }

    }

    /**
     * Runs on the global server thread.
     */
    private void beat() {

        if (closed) {
            return;
        }
        if (skipped.get() > 0) {
            skipped.decrementAndGet();
            return;
        }
        final InferenceServer current = server.get();
        if (!current.isLinked() || !inFlight.compareAndSet(false, true)) {
            return;
        }
        final long epoch = current.requestEpoch();
        try {
            final ServerSnapshot status = environment.platform().serverSnapshot();
            if (status == null) {
                inFlight.set(false);
                stopUnsupported();
                return;
            }
            environment.scheduler().scheduleAsync(() -> send(current, epoch, status), TickSchedule.instant());
        } catch (final LinkageError old) {
            inFlight.set(false);
            stopUnsupported();
        } catch (final RuntimeException exception) {
            inFlight.set(false);
            logger.debug("Could not read the server state for the heartbeat", exception);
        }

    }

    private void stopUnsupported() {

        logger.debug("This platform does not report its server state, so no heartbeat is sent");
        synchronized (this) {
            unsupported = true;
            if (task != null) {
                task.cancel();
                task = null;
            }
        }

    }

    /**
     * A reload replaces the client, while relinking changes credentials on the same client.
     */
    static boolean sameLink(
        final @NotNull InferenceServer active,
        final @NotNull InferenceServer source,
        final long epoch
    ) {

        return active == source && source.isLinked() && source.isCurrent(epoch);

    }

    private void send(
        final @NotNull InferenceServer current,
        final long epoch,
        final @NotNull ServerSnapshot status
    ) {

        try {
            if (closed || task == null || !sameLink(server.get(), current, epoch)) {
                inFlight.set(false);
                return;
            }
            final ServerIcon.Image image = icon.read();
            final boolean sendIcon = image != null && !image.sha().equals(sentIconSha);
            final long uptime = (System.currentTimeMillis() - ManagementFactory.getRuntimeMXBean().getStartTime()) / 1000L;
            final Map<String, Object> body = payload.build(status, uptime, image, sendIcon, HostSnapshot.capture(), updateReport());
            current.account().heartbeat(body).whenComplete((result, failure) -> {
                try {
                    if (closed || task == null || !sameLink(server.get(), current, epoch)) {
                        return;
                    }
                    if (result != null) {
                        answered(result, image, sendIcon);
                    } else {
                        failed(failure != null ? String.valueOf(failure.getMessage()) : "no answer", false);
                    }
                } finally {
                    inFlight.set(false);
                }
            });
        } catch (final RuntimeException exception) {
            inFlight.set(false);
            if (!closed && task != null && sameLink(server.get(), current, epoch)) {
                failed(String.valueOf(exception.getMessage()), false);
            }
        }

    }

    /**
     * The state of the update for the next beat; the plugin owns the update, so this only reads it.
     */
    private @NotNull UpdateReport updateReport() {

        if (!remoteUpdate) {
            return new UpdateReport(UpdateReport.STATE_DISABLED, "");
        }
        final UpdateControl control = updates();
        if (control == null) {
            return new UpdateReport(UpdateReport.STATE_DISABLED, "update is not supported by this React version");
        }
        final UpdatePhase phase = control.phase();
        return new UpdateReport(phase.state(), phase.note());

    }

    /**
     * Asks the plugin to check and stage the latest releases. The plugin ignores the call while one is running.
     */
    private void requestUpdate() {

        final UpdateControl control = remoteUpdate ? updates() : null;
        if (control != null && control.request()) {
            logger.info("The site asked to update React and the RCP: downloading the latest releases");
        }

    }

    private @Nullable UpdateControl updates() {

        try {
            return environment.updates();
        } catch (final LinkageError old) {
            return null;
        }

    }

    private void answered(
            final @NotNull AccountClient.HeartbeatResult result,
            final @Nullable ServerIcon.Image image,
            final boolean sentImage
    ) {

        if (result.accepted()) {
            failures.set(0);
            if (result.update()) {
                requestUpdate();
            }
            if (image == null || result.needIcon()) {
                sentIconSha = null;
            } else if (sentImage) {
                sentIconSha = image.sha();
            }
            return;
        }
        if (result.status() == 429) {
            logger.debug("The site asked for fewer heartbeats");
            return;
        }
        failed("HTTP " + result.status(), result.status() == 401 || result.status() == 403);

    }

    /**
     * @param quiet whether the site refused the link, which the model refresh already reports
     */
    private void failed(
            final @NotNull String reason,
            final boolean quiet
    ) {

        final int count = failures.incrementAndGet();
        skipped.set(count == 1 ? 0 : Math.min(MAX_SKIPPED_BEATS, (1 << Math.min(count - 1, 10)) - 1));
        logger.debug("Could not send the heartbeat ({}/{}): {}", count, WARN_AFTER_FAILURES, reason);
        if (count == WARN_AFTER_FAILURES && !quiet) {
            logger.warn("Could not send the server heartbeat to the site: {}. It keeps trying quietly.", reason);
        }

    }

}
