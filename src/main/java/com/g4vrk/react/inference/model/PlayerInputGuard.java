package com.g4vrk.react.inference.model;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;

/**
 * Players can share a lock, but only their own reset invalidates queued input.
 */
final class PlayerInputGuard {

    private final Object[] locks = new Object[64];
    private final ConcurrentMap<UUID, Long> generations = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    PlayerInputGuard() {

        for (int i = 0; i < locks.length; i++) {
            locks[i] = new Object();
        }

    }

    @NotNull Object lock(final @NotNull UUID player) {

        return locks[index(player)];

    }

    long generation(final @NotNull UUID player) {

        final Long current = generations.get(player);
        return current != null ? current : generations.computeIfAbsent(player, ignored -> sequence.incrementAndGet());

    }

    boolean current(
        final @NotNull UUID player,
        final long generation
    ) {

        final Long current = generations.get(player);
        return current != null && current == generation;

    }

    void invalidate(final @NotNull UUID player) {

        generations.remove(player);

    }

    void invalidateAll() {

        generations.clear();

    }

    private int index(final @NotNull UUID player) {

        return (player.hashCode() & Integer.MAX_VALUE) % locks.length;

    }

}
