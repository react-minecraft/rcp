package com.g4vrk.react.inference.capture;

import com.g4vrk.react.api.rcp.capture.CaptureSegment;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Cuts the segments of one connection into fights: a segment goes out when it ends within 4 s before an event
 * or starts within 3 s after one, and a fight ends after 10 s without events. Used by the capture thread only.
 *
 * <p>Times are in 0.1 ms since the start of the capture session.</p>
 */
final class FightBuffer {

    static final int PREHISTORY = 4;
    static final int BATCH_SEGMENTS = 5;

    private static final long BEFORE_EVENT = 40_000L;
    private static final long AFTER_EVENT = 30_000L;
    private static final long FIGHT_PAUSE = 100_000L;
    /**
     * Compile time constants, so the capture API class itself is not loaded.
     */
    private static final int EVENTS = CaptureSegment.ATTACK | CaptureSegment.CRYSTAL
            | CaptureSegment.ANCHOR | CaptureSegment.TOTEM;

    private final Deque<Segment> history = new ArrayDeque<>(PREHISTORY + 1);
    private final List<Segment> pending = new ArrayList<>();
    private final Consumer<Batch> output;

    private @Nullable Segment latest;
    private boolean fighting;
    private int fight;
    private long eventEnd;

    FightBuffer(final @NotNull Consumer<Batch> output) {

        this.output = output;

    }

    void add(final @NotNull Segment segment) {

        if (fighting && segment.start() - eventEnd >= FIGHT_PAUSE) {
            end();
        }
        latest = segment;
        if ((segment.flags() & EVENTS) != 0) {
            if (!fighting) {
                fighting = true;
                fight++;
            }
            for (final Segment earlier : history) {
                if (segment.start() - earlier.end() <= BEFORE_EVENT) {
                    pending.add(earlier);
                }
            }
            history.clear();
            pending.add(segment);
            eventEnd = segment.end();
        } else if (fighting && segment.start() - eventEnd <= AFTER_EVENT) {
            pending.add(segment);
        } else {
            history.add(segment);
            if (history.size() > PREHISTORY) {
                history.poll();
            }
        }
        while (pending.size() >= BATCH_SEGMENTS) {
            emit(BATCH_SEGMENTS, false);
        }
        if (fighting && segment.end() - eventEnd >= FIGHT_PAUSE) {
            end();
        }

    }

    /**
     * Closes the open fight, sending what is left of it.
     */
    void end() {

        if (fighting) {
            fighting = false;
            emit(pending.size(), true);
        }

    }

    private void emit(
            final int segments,
            final boolean last
    ) {

        final List<Segment> head = pending.subList(0, segments);
        final Batch batch = new Batch(fight, last, latest, List.copyOf(head));
        head.clear();
        output.accept(batch);

    }

    /**
     * A copy of one captured segment.
     */
    record Segment(
            int index,
            int format,
            long start,
            long end,
            int ticks,
            int flags,
            long signals,
            int serverProtocol,
            int clientProtocol,
            byte @NotNull [] data
    ) {
    }

    /**
     * Segments of one fight that go out together.
     *
     * @param fight    the number of the fight within the connection
     * @param last     whether the fight is over
     * @param latest   the newest segment of the connection, the source of the batch wide fields
     * @param segments the segments, possibly none in the last batch of a fight
     */
    record Batch(
            int fight,
            boolean last,
            @NotNull Segment latest,
            @NotNull List<Segment> segments
    ) {

        int ticks() {

            int ticks = 0;
            for (final Segment segment : segments) {
                ticks += segment.ticks();
            }
            return ticks;

        }

        int bytes() {

            int bytes = 0;
            for (final Segment segment : segments) {
                bytes += segment.data().length;
            }
            return bytes;

        }

    }

}
