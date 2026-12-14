package com.g4vrk.react.inference.heartbeat;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.ManagementFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * JVM memory and process CPU load of the server.
 *
 * @param ramUsedMb used JVM heap in megabytes
 * @param ramMaxMb  the heap limit in megabytes, or {@code 0} when the JVM has none
 * @param cpu       the CPU load of this process in percent from 0 to 100, or {@code null} when unavailable
 */
public record HostSnapshot(
        int ramUsedMb,
        int ramMaxMb,
        @Nullable Double cpu
) {

    private static final long MEGABYTE = 1024L * 1024L;

    /**
     * Reads the current values. Does not touch any Bukkit API, so it is safe off the server thread.
     *
     * @return the metrics
     */
    public static @NotNull HostSnapshot capture() {

        final Runtime runtime = Runtime.getRuntime();
        final long max = runtime.maxMemory();
        return new HostSnapshot(
                megabytes(runtime.totalMemory() - runtime.freeMemory()),
                max == Long.MAX_VALUE ? 0 : megabytes(max),
                processCpu()
        );

    }

    private static int megabytes(final long bytes) {

        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, bytes / MEGABYTE));

    }

    private static @Nullable Double processCpu() {

        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean system) {
                return system.getProcessCpuLoad() * 100.0D;
            }
        } catch (final RuntimeException | LinkageError unavailable) {
            return null;
        }
        return null;

    }

}
