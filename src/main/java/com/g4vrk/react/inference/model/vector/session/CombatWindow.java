package com.g4vrk.react.inference.model.vector.session;

/**
 * Tracks elapsed combat time independently of wall-clock corrections.
 */
public final class CombatWindow {

    private static final long NANOS_PER_TICK = 50_000_000L;
    private volatile long activeUntilNanos;

    public boolean isActive() {

        final long deadline = activeUntilNanos;
        return deadline != 0L && deadline - System.nanoTime() >= 0L;

    }

    public void extend(final long durationTicks) {

        if (durationTicks <= 0L) {
            reset();
            return;
        }
        final long ticks = Math.min(durationTicks, Long.MAX_VALUE / NANOS_PER_TICK);
        activeUntilNanos = System.nanoTime() + ticks * NANOS_PER_TICK;

    }

    public void reset() {

        activeUntilNanos = 0L;

    }

}
