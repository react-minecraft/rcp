package com.g4vrk.react.inference.capture;

import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The batch queues: one batch of a connection in flight, up to {@value #MAX_WAITING} waiting and 32 MB on the
 * server. Overflow drops the oldest batches and counts their ticks into the next one. A sequence number is taken
 * when a batch is sent and only counts once the site may have the batch, even if a later retry is refused.
 *
 * <p>Used by the capture thread only.</p>
 */
final class BatchSender {

    static final int MAX_WAITING = 6;
    static final long MAX_BYTES = 32L * 1024L * 1024L;

    private static final int RETRIES = 2;
    private static final long PACE = TimeUnit.SECONDS.toNanos(1L);
    private static final long PAUSE = TimeUnit.MINUTES.toNanos(5L);
    private static final long MAX_RETRY_SECONDS = 30L;

    private final Logger logger;
    private final Function<byte[], @Nullable CompletableFuture<Reply>> transport;
    private final Clock clock;
    private final Runnable onStop;
    private final SecureRandom random = new SecureRandom();
    private final Map<Long, Outbox> outboxes = new HashMap<>();

    private long bytes;
    private long order;
    private long pausedUntil;
    private boolean stopped;

    BatchSender(
            final @NotNull Logger logger,
            final @NotNull Function<byte[], @Nullable CompletableFuture<Reply>> transport,
            final @NotNull Clock clock,
            final @NotNull Runnable onStop
    ) {

        this.logger = logger;
        this.transport = transport;
        this.clock = clock;
        this.onStop = onStop;
        this.pausedUntil = clock.nanos();

    }

    void offer(
            final long connection,
            final @NotNull UUID player,
            final FightBuffer.@NotNull Batch batch
    ) {

        if (stopped) {
            return;
        }
        final Outbox box = outboxes.computeIfAbsent(connection, ignored -> new Outbox(
                connection,
                player,
                new UUID(random.nextLong(), random.nextLong()),
                clock.nanos()
        ));
        box.waiting.add(new Queued(order++, batch));
        bytes += batch.bytes();
        if (box.waiting.size() > MAX_WAITING) {
            evict(box);
        }
        while (bytes > MAX_BYTES) {
            evict(oldest());
        }
        pump(box);

    }

    /**
     * Forgets the connection once its queue has drained.
     */
    void end(final long connection) {

        final Outbox box = outboxes.get(connection);
        if (box != null) {
            box.ended = true;
            pump(box);
        }

    }

    void clear() {

        for (final Outbox box : outboxes.values()) {
            box.waiting.clear();
        }
        outboxes.clear();
        bytes = 0L;

    }

    /**
     * Allows sending again after the site stopped it.
     */
    void resume() {

        stopped = false;
        pausedUntil = clock.nanos();

    }

    int connections() {

        return outboxes.size();

    }

    private void pump(final @NotNull Outbox box) {

        if (stopped || box.busy || outboxes.get(box.connection) != box) {
            return;
        }
        if (box.waiting.isEmpty()) {
            if (box.ended) {
                outboxes.remove(box.connection);
            }
            return;
        }
        final long now = clock.nanos();
        final long wait = Math.max(box.nextSend - now, pausedUntil - now);
        if (wait > 0L) {
            box.busy = true;
            clock.schedule(() -> release(box), wait);
            return;
        }

        final Queued queued = box.waiting.poll();
        final FightBuffer.Batch original = queued.batch();
        final List<FightBuffer.Segment> segments = original.segments();
        FightBuffer.Batch batch = original;
        byte[] body;
        while (true) {
            body = BatchCodec.gzip(BatchCodec.encode(batch, box.player, box.session, box.seq, box.dropped));
            if (body.length <= BatchCodec.WIRE_LIMIT || batch.segments().size() <= 1) {
                break;
            }
            final int half = batch.segments().size() / 2;
            batch = new FightBuffer.Batch(original.fight(), false, original.latest(), segments.subList(0, half));
        }
        bytes -= batch.bytes();
        if (batch != original) {
            /*
             * Keep one queue slot for the whole remainder, without retaining the sent prefix.
             */
            final List<FightBuffer.Segment> tail = List.copyOf(segments.subList(batch.segments().size(), segments.size()));
            final FightBuffer.Batch remaining = new FightBuffer.Batch(original.fight(), original.last(), original.latest(), tail);
            box.waiting.addFirst(new Queued(queued.order(), remaining));
        }
        final Sending sending = new Sending(box, batch.ticks(), box.dropped, body);
        box.dropped = 0L;
        box.busy = true;
        box.nextSend = now + PACE;
        attempt(sending, 0);

    }

    private void attempt(
            final @NotNull Sending sending,
            final int attempt
    ) {

        final CompletableFuture<Reply> call;
        try {
            call = transport.apply(sending.body());
        } catch (final RuntimeException exception) {
            logger.debug("Could not send a capture batch", exception);
            lose(sending, false);
            return;
        }
        if (call == null) {
            lose(sending, false);
            return;
        }
        call.whenComplete((reply, failure) -> clock.schedule(() -> answered(sending, attempt, reply), 0L));

    }

    private void answered(
            final @NotNull Sending sending,
            final int attempt,
            final @Nullable Reply reply
    ) {

        final Outbox box = sending.box();
        if (stopped || outboxes.get(box.connection) != box) {
            return;
        }
        final int status = reply == null ? 0 : reply.status();
        switch (status) {
            case 200 -> accepted(box, reply);
            case 401, 403, 404, 426 -> stop(status);
            case 402 -> {
                pausedUntil = clock.nanos() + PAUSE;
                lose(sending, false);
            }
            case 413, 422 -> lose(sending, false);
            case 0, 429, 503 -> {
                if (status == 0) {
                    box.unanswered = true;
                }
                if (attempt < RETRIES) {
                    clock.schedule(() -> retry(sending, attempt + 1), retryDelay(reply));
                } else {
                    lose(sending, false);
                }
            }
            default -> lose(sending, true);
        }

    }

    private void retry(
            final @NotNull Sending sending,
            final int attempt
    ) {

        if (stopped || outboxes.get(sending.box().connection) != sending.box()) {
            return;
        }
        final long wait = pausedUntil - clock.nanos();
        if (wait > 0L) {
            clock.schedule(() -> retry(sending, attempt), wait);
            return;
        }
        attempt(sending, attempt);

    }

    private void accepted(
            final @NotNull Outbox box,
            final @NotNull Reply reply
    ) {

        box.seq++;
        final BatchCodec.Flag flag = BatchCodec.flag(reply.body());
        if (flag != null) {
            logger.info(
                    "Fight capture flag for {}: case {}, level {}. The React plugin does not receive it yet",
                    box.player,
                    flag.caseId(),
                    flag.level()
            );
        }
        release(box);

    }

    private void lose(
            final @NotNull Sending sending,
            final boolean consumed
    ) {

        final Outbox box = sending.box();
        if (consumed || box.unanswered) {
            box.seq++;
        }
        box.dropped += sending.dropped() + sending.ticks();
        release(box);

    }

    private void release(final @NotNull Outbox box) {

        box.unanswered = false;
        box.busy = false;
        pump(box);

    }

    private void stop(final int status) {

        stopped = true;
        clear();
        logger.warn("The React site refused fight capture with HTTP {}, it stays off until a reload", status);
        onStop.run();

    }

    private void evict(final @NotNull Outbox box) {

        final FightBuffer.Batch batch = box.waiting.remove().batch();
        bytes -= batch.bytes();
        box.dropped += batch.ticks();

    }

    private @NotNull Outbox oldest() {

        Outbox oldest = null;
        for (final Outbox box : outboxes.values()) {
            final Queued head = box.waiting.peek();
            if (head != null && (oldest == null || head.order() < oldest.waiting.element().order())) {
                oldest = box;
            }
        }
        if (oldest == null) {
            throw new IllegalStateException("Queued bytes without a queued batch");
        }
        return oldest;

    }

    private static long retryDelay(final @Nullable Reply reply) {

        long seconds = 1L;
        if (reply != null && reply.retryAfter() != null) {
            try {
                seconds = Math.max(1L, Math.min(MAX_RETRY_SECONDS, Long.parseLong(reply.retryAfter().strip())));
            } catch (final NumberFormatException ignored) {
                seconds = 1L;
            }
        }
        return TimeUnit.SECONDS.toNanos(seconds);

    }

    /**
     * The time and the capture thread.
     */
    interface Clock {

        long nanos();

        void schedule(
                final @NotNull Runnable task,
                final long delayNanos
        );

    }

    record Reply(
            int status,
            @Nullable String retryAfter,
            byte @NotNull [] body
    ) {
    }

    private record Queued(
            long order,
            FightBuffer.@NotNull Batch batch
    ) {
    }

    private record Sending(
            @NotNull Outbox box,
            int ticks,
            long dropped,
            byte @NotNull [] body
    ) {
    }

    private static final class Outbox {

        private final long connection;
        private final UUID player;
        private final UUID session;
        private final Deque<Queued> waiting = new ArrayDeque<>();

        private int seq;
        private long dropped;
        private long nextSend;
        private boolean busy;
        private boolean unanswered;
        private boolean ended;

        private Outbox(
                final long connection,
                final @NotNull UUID player,
                final @NotNull UUID session,
                final long now
        ) {

            this.connection = connection;
            this.player = player;
            this.session = session;
            this.nextSend = now;

        }

    }

}
