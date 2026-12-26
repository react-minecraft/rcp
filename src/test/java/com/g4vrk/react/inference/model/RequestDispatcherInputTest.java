package com.g4vrk.react.inference.model;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers queued input across resets, disconnects and shared locks.
 */
class RequestDispatcherInputTest {

    @Test
    void resetOnlyInvalidatesThePlayerWhoLeft() {

        final PlayerInputGuard guards = new PlayerInputGuard();
        final UUID first = new UUID(0L, 1L);
        final UUID second = new UUID(0L, 65L);
        final long firstGeneration = guards.generation(first);
        final long secondGeneration = guards.generation(second);

        guards.invalidate(first);
        assertTrue(guards.current(second, secondGeneration));
        assertFalse(guards.current(first, firstGeneration));
        final long rejoined = guards.generation(first);
        assertFalse(guards.current(first, firstGeneration));
        assertTrue(guards.current(first, rejoined));

        guards.invalidateAll();
        assertFalse(guards.current(first, rejoined));
        assertFalse(guards.current(second, secondGeneration));

    }

    @Test
    void waitingInputIsRejectedAfterReset() throws Exception {

        final PlayerInputGuard guards = new PlayerInputGuard();
        final UUID player = UUID.randomUUID();
        final CountDownLatch started = new CountDownLatch(1);
        final CompletableFuture<Boolean> accepted;
        synchronized (guards.lock(player)) {
            accepted = CompletableFuture.supplyAsync(() -> {
                final long generation = guards.generation(player);
                started.countDown();
                synchronized (guards.lock(player)) {
                    return guards.current(player, generation);
                }
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            guards.invalidate(player);
        }
        assertFalse(accepted.get(5, TimeUnit.SECONDS));

    }

}
