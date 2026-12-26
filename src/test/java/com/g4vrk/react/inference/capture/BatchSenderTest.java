package com.g4vrk.react.inference.capture;

import com.g4vrk.react.inference.capture.protocol.schema.CaptureBatch;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.helpers.NOPLogger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The batch queue against a scripted site and a manual clock.
 */
final class BatchSenderTest {

    private static final long CONNECTION = 1L;

    private final FakeClock clock = new FakeClock();
    private final List<byte[]> bodies = new ArrayList<>();
    private final List<CompletableFuture<BatchSender.Reply>> calls = new ArrayList<>();

    private boolean linked = true;
    private int stops;

    private final BatchSender sender = new BatchSender(
            NOPLogger.NOP_LOGGER,
            body -> {
                if (!linked) {
                    return null;
                }
                bodies.add(body);
                final CompletableFuture<BatchSender.Reply> call = new CompletableFuture<>();
                calls.add(call);
                return call;
            },
            clock,
            () -> stops++
    );

    @Test
    void overflowDropsTheOldestWithoutHolesInTheNumbers() {

        for (int index = 0; index < 12; index++) {
            offer(index);
        }
        for (int answered = 0; answered < calls.size(); answered++) {
            answer(answered, 200);
        }

        assertEquals(1 + BatchSender.MAX_WAITING, bodies.size());
        for (int index = 0; index < bodies.size(); index++) {
            assertEquals(index, batch(index).seq());
        }
        assertEquals((11 - BatchSender.MAX_WAITING) * 20L, batch(1).dropped());
        assertEquals(0L, batch(2).dropped());

    }

    @Test
    void aRetryRepeatsTheSameBytesAfterTheAskedDelay() {

        offer(0);
        calls.get(0).complete(new BatchSender.Reply(429, "5", new byte[0]));
        clock.advance(4);
        assertEquals(1, bodies.size());

        clock.advance(1);
        answer(1, 503);
        clock.advance(1);
        answer(2, 200);
        offer(1);
        clock.advance(1);

        assertArrayEquals(bodies.get(0), bodies.get(1));
        assertArrayEquals(bodies.get(0), bodies.get(2));
        assertEquals(1L, batch(3).seq());
        assertEquals(0L, batch(3).dropped());

    }

    @ParameterizedTest
    @ValueSource(ints = {429, 503})
    void aRefusalAfterTwoRetriesKeepsTheNumber(final int status) {

        offer(0);
        for (int attempt = 0; attempt < 3; attempt++) {
            answer(attempt, status);
            clock.advance(1);
        }
        offer(1);
        clock.advance(1);

        assertEquals(4, bodies.size());
        assertEquals(0L, batch(3).seq());
        assertEquals(20L, batch(3).dropped());

    }

    @Test
    void aTimeoutIsRetriedTwiceAndThenTakesTheNumber() {

        offer(0);
        for (int attempt = 0; attempt < 3; attempt++) {
            calls.get(attempt).completeExceptionally(new TimeoutException());
            clock.advance(1);
        }
        offer(1);
        clock.advance(1);

        assertArrayEquals(bodies.get(0), bodies.get(2));
        assertEquals(1L, batch(3).seq());
        assertEquals(20L, batch(3).dropped());

    }

    @ParameterizedTest
    @ValueSource(ints = {413, 422, 429, 503})
    void aRefusalCannotFreeTheNumberOfAnUnansweredAttempt(final int status) {

        offer(0);
        offer(1);
        calls.get(0).completeExceptionally(new TimeoutException());
        clock.advance(1);
        answer(1, 429);
        clock.advance(1);
        answer(2, status);
        clock.advance(1);

        assertEquals(4, bodies.size());
        assertEquals(1L, batch(3).seq());
        assertEquals(20L, batch(3).dropped());

        offer(2);
        answer(3, 422);
        clock.advance(1);
        assertEquals(1L, batch(4).seq());

    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 404, 426})
    void aRefusedCaptureStopsUntilResumed(final int status) {

        offer(0);
        offer(1);
        answer(0, status);
        offer(2);
        clock.advance(600);

        assertEquals(1, bodies.size());
        assertEquals(1, stops);
        assertEquals(0, sender.connections());

        sender.resume();
        offer(3);

        assertEquals(2, bodies.size());

    }

    @Test
    void paymentRequiredPausesForFiveMinutes() {

        offer(0);
        offer(1);
        answer(0, 402);
        clock.advance(299);
        assertEquals(1, bodies.size());

        clock.advance(1);

        assertEquals(2, bodies.size());
        assertEquals(0L, batch(1).seq());
        assertEquals(20L, batch(1).dropped());

    }

    @ParameterizedTest
    @ValueSource(ints = {429, 503})
    void paymentRequiredAlsoPausesRetriesOfOtherConnections(final int status) {

        offer(0);
        final FightBuffer.Segment segment = segment(1, new byte[] {1});
        sender.offer(2L, new UUID(0L, 2L), new FightBuffer.Batch(1, false, segment, List.of(segment)));
        answer(0, status);
        answer(1, 402);
        clock.advance(299);
        assertEquals(2, bodies.size());

        clock.advance(1);
        assertEquals(3, bodies.size());
        assertArrayEquals(bodies.get(0), bodies.get(2));

    }

    @ParameterizedTest
    @ValueSource(ints = {413, 422})
    void aRejectedBatchIsNotRepeatedAndKeepsTheNumber(final int status) {

        offer(0);
        offer(1);
        answer(0, status);
        clock.advance(1);

        assertEquals(2, bodies.size());
        assertEquals(0L, batch(1).seq());
        assertEquals(20L, batch(1).dropped());

    }

    @Test
    void aConflictIsNotRepeatedAndTakesTheNumber() {

        offer(0);
        offer(1);
        answer(0, 409);
        clock.advance(1);

        assertEquals(2, bodies.size());
        assertEquals(1L, batch(1).seq());

    }

    @Test
    void anUnlinkedServerLosesBatchesWithoutTakingNumbers() {

        linked = false;
        offer(0);
        clock.advance(1);
        linked = true;
        offer(1);
        clock.advance(1);

        assertEquals(0L, batch(0).seq());
        assertEquals(20L, batch(0).dropped());

    }

    @Test
    void anEndedConnectionIsForgottenOnceDrained() {

        offer(0);
        offer(1);
        sender.end(CONNECTION);
        assertEquals(1, sender.connections());

        answer(0, 200);
        clock.advance(1);
        answer(1, 200);
        clock.advance(1);

        assertEquals(0, sender.connections());

    }

    @Test
    void anOversizedBatchIsSplit() {

        offerOversized();
        for (int answered = 0; answered < calls.size(); answered++) {
            answer(answered, 200);
            clock.advance(1);
        }

        assertEquals(4, bodies.size());
        for (int index = 0; index < bodies.size(); index++) {
            assertTrue(bodies.get(index).length <= BatchCodec.WIRE_LIMIT);
            assertEquals(index, batch(index).seq());
            assertEquals(index, batch(index).segments(0).index());
            assertEquals(index == 3, batch(index).last());
        }

    }

    @Test
    void repeatedSplitsKeepOneQueueSlotForTheRemainingSegments() {

        offerOversized();
        for (int index = 1; index < BatchSender.MAX_WAITING; index++) {
            offer(3 + index);
        }
        for (int call = 0; call < calls.size(); call++) {
            answer(call, 200);
        }

        assertEquals(4 + BatchSender.MAX_WAITING - 1, bodies.size());
        for (int index = 0; index < bodies.size(); index++) {
            assertEquals(index, batch(index).segments(0).index());
            assertEquals(0L, batch(index).dropped());
        }

    }

    private void offerOversized() {

        final Random random = new Random(1L);
        final List<FightBuffer.Segment> segments = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            final byte[] data = new byte[40 * 1024];
            random.nextBytes(data);
            segments.add(segment(index, data));
        }
        sender.offer(CONNECTION, new UUID(0L, 1L), new FightBuffer.Batch(1, true, segments.get(3), segments));

    }

    private void offer(final int index) {

        final FightBuffer.Segment segment = segment(index, new byte[] {(byte) index});
        sender.offer(CONNECTION, new UUID(0L, 1L), new FightBuffer.Batch(1, false, segment, List.of(segment)));

    }

    private void answer(
            final int call,
            final int status
    ) {

        calls.get(call).complete(new BatchSender.Reply(status, null, new byte[0]));
        clock.advance(0);
        if (status == 200) {
            clock.advance(1);
        }

    }

    private @NotNull CaptureBatch batch(final int body) {

        try (final GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(bodies.get(body)))) {
            return CaptureBatch.getRootAsCaptureBatch(ByteBuffer.wrap(input.readAllBytes()));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }

    }

    private static FightBuffer.@NotNull Segment segment(
            final int index,
            final byte @NotNull [] data
    ) {

        return new FightBuffer.Segment(index, 1, index, index + 1L, 20, 1, 1L, 754, 754, data);

    }

    private static final class FakeClock implements BatchSender.Clock {

        private final PriorityQueue<Task> tasks = new PriorityQueue<>(
                Comparator.comparingLong(Task::at).thenComparingLong(Task::order)
        );

        private long now;
        private long order;

        @Override
        public long nanos() {

            return now;

        }

        @Override
        public void schedule(
                final @NotNull Runnable task,
                final long delayNanos
        ) {

            tasks.add(new Task(now + delayNanos, order++, task));

        }

        private void advance(final long seconds) {

            final long until = now + TimeUnit.SECONDS.toNanos(seconds);
            while (!tasks.isEmpty() && tasks.peek().at() <= until) {
                final Task task = tasks.poll();
                now = task.at();
                task.run().run();
            }
            now = until;

        }

    }

    private record Task(
            long at,
            long order,
            @NotNull Runnable run
    ) {
    }

}
