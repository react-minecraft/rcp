package com.g4vrk.react.inference.model.vector.model;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the ring buffer bounds that decide which Vector frames reach a request.
 */
class FrameHistoryTest {

    @Test
    void rejectsNonPositiveCapacityAndNegativeWindows() {

        assertThrows(IllegalArgumentException.class, () -> new FrameHistory(0));
        assertThrows(IllegalArgumentException.class, () -> new FrameHistory(-1));

        final FrameHistory history = new FrameHistory(2);
        assertThrows(IllegalArgumentException.class, () -> history.latest(-1));

    }

    @Test
    void keepsTheNewestFramesInOrderAfterWrapping() {

        final FrameHistory history = new FrameHistory(3);
        final AimFrame[] frames = frames(5);
        for (final AimFrame frame : frames) {
            history.addFrame(frame);
        }

        assertTrue(history.isFull());
        assertEquals(3, history.size());
        assertEquals(3, history.capacity());
        assertEquals(List.of(frames[2], frames[3], frames[4]), history.getSnapshot());
        assertArrayEquals(new AimFrame[] {frames[3], frames[4]}, history.latest(2));
        assertArrayEquals(new AimFrame[] {frames[2], frames[3], frames[4]}, history.latest(3));
        assertArrayEquals(new AimFrame[0], history.latest(0));
        assertNull(history.latest(4));

    }

    @Test
    void servesPartialWindowsBeforeTheBufferFills() {

        final FrameHistory history = new FrameHistory(4);
        final AimFrame[] frames = frames(2);
        history.addFrame(frames[0]);
        history.addFrame(frames[1]);

        assertFalse(history.isFull());
        assertEquals(2, history.size());
        assertEquals(List.of(frames[0], frames[1]), history.getSnapshot());
        assertArrayEquals(new AimFrame[] {frames[0], frames[1]}, history.latest(2));
        assertNull(history.latest(3));
        assertNull(history.pollSnapshot(1));

    }

    @Test
    void pollsTheFirstFullSnapshotAtOnceThenEveryStep() {

        final FrameHistory history = new FrameHistory(2);
        final AimFrame[] frames = frames(5);
        history.addFrame(frames[0]);
        assertNull(history.pollSnapshot(3));

        history.addFrame(frames[1]);
        assertEquals(List.of(frames[0], frames[1]), history.pollSnapshot(3));

        history.addFrame(frames[2]);
        assertNull(history.pollSnapshot(3));
        history.addFrame(frames[3]);
        assertNull(history.pollSnapshot(3));
        history.addFrame(frames[4]);
        assertEquals(List.of(frames[3], frames[4]), history.pollSnapshot(3));
        assertNull(history.pollSnapshot(3));

    }

    @Test
    void nonPositiveStepsPollOncePerFrame() {

        final FrameHistory history = new FrameHistory(1);
        final AimFrame[] frames = frames(2);
        history.addFrame(frames[0]);
        assertEquals(List.of(frames[0]), history.pollSnapshot(0));
        assertNull(history.pollSnapshot(0));

        history.addFrame(frames[1]);
        assertEquals(List.of(frames[1]), history.pollSnapshot(-5));

    }

    @Test
    void clearStartsOverIncludingTheFirstSnapshot() {

        final FrameHistory history = new FrameHistory(2);
        final AimFrame[] frames = frames(4);
        history.addFrame(frames[0]);
        history.addFrame(frames[1]);
        assertEquals(List.of(frames[0], frames[1]), history.pollSnapshot(10));

        history.clear();
        assertEquals(0, history.size());
        assertFalse(history.isFull());
        assertEquals(List.of(), history.getSnapshot());

        history.addFrame(frames[2]);
        history.addFrame(frames[3]);
        assertEquals(List.of(frames[2], frames[3]), history.pollSnapshot(10));

    }

    private static AimFrame @NotNull [] frames(final int count) {

        final AimFrame[] frames = new AimFrame[count];
        for (int index = 0; index < count; index++) {
            frames[index] = new AimFrame(index, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, null);
        }
        return frames;

    }

}
