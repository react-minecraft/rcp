package com.g4vrk.react.inference.capture;

import com.g4vrk.react.api.rcp.capture.CaptureSegment;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which segments of a connection belong to a fight. Segments here are 1 s long and follow each other.
 */
final class FightBufferTest {

    private static final long SECOND = 10_000L;

    private final List<FightBuffer.Batch> batches = new ArrayList<>();
    private final FightBuffer buffer = new FightBuffer(batches::add);

    @Test
    void theSecondsBeforeTheFirstEventGoOutOnce() {

        for (int index = 0; index < 6; index++) {
            buffer.add(segment(index, 0));
        }
        assertTrue(batches.isEmpty());

        for (int index = 6; index < 11; index++) {
            buffer.add(segment(index, CaptureSegment.ATTACK));
        }
        buffer.end();

        assertEquals(List.of(2, 3, 4, 5, 6, 7, 8, 9, 10), indexes());

    }

    @Test
    void aFightEndsAfterTenQuietSecondsAndTheNextOneIsNumbered() {

        buffer.add(segment(0, CaptureSegment.CRYSTAL));
        for (int index = 1; index <= 9; index++) {
            buffer.add(segment(index, 0));
        }
        assertTrue(batches.stream().noneMatch(FightBuffer.Batch::last));

        buffer.add(segment(10, 0));

        assertTrue(batches.get(batches.size() - 1).last());
        assertEquals(List.of(0, 1, 2, 3, 4), indexes());

        buffer.add(segment(11, CaptureSegment.TOTEM));
        buffer.end();

        assertEquals(2, batches.get(batches.size() - 1).fight());
        assertEquals(List.of(0, 1, 2, 3, 4, 7, 8, 9, 10, 11), indexes());

    }

    @Test
    void nothingGoesOutWithoutAnEvent() {

        for (int index = 0; index < 30; index++) {
            buffer.add(segment(index, CaptureSegment.GAP));
        }
        buffer.end();

        assertTrue(batches.isEmpty());

    }

    private List<Integer> indexes() {

        return batches.stream()
                .flatMap(batch -> batch.segments().stream())
                .map(FightBuffer.Segment::index)
                .toList();

    }

    private static FightBuffer.Segment segment(
            final int index,
            final int flags
    ) {

        return new FightBuffer.Segment(
                index,
                1,
                index * SECOND,
                (index + 1) * SECOND,
                20,
                flags,
                1L,
                754,
                754,
                new byte[] {(byte) index}
        );

    }

}
