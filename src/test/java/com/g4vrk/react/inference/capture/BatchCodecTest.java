package com.g4vrk.react.inference.capture;

import com.g4vrk.react.inference.capture.protocol.schema.CaptureBatch;
import com.g4vrk.react.inference.capture.protocol.schema.CaptureResponse;
import com.g4vrk.react.inference.capture.protocol.schema.Flag;
import com.g4vrk.react.inference.capture.protocol.schema.Mode;
import com.google.flatbuffers.FlatBufferBuilder;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The wire form of batches and answers.
 */
final class BatchCodecTest {

    private static final Path REFERENCE = Path.of("protocol/capture/reference");

    @Test
    void matchesTheReferenceFiles() throws IOException {

        final FightBuffer.Segment segment = new FightBuffer.Segment(
                3,
                1,
                123_456L,
                123_956L,
                1,
                3,
                2047L,
                754,
                754,
                Files.readAllBytes(REFERENCE.resolve("segment-v1.bin"))
        );
        final byte[] batch = BatchCodec.encode(
                new FightBuffer.Batch(2, true, segment, List.of(segment)),
                UUID.fromString("00112233-4455-6677-8899-aabbccddeeff"),
                UUID.fromString("01234567-89ab-cdef-fedc-ba9876543210"),
                7,
                40L
        );

        assertArrayEquals(Files.readAllBytes(REFERENCE.resolve("batch-v1.bin")), batch);
        assertEquals(
                new BatchCodec.Flag("case-1", 2),
                BatchCodec.flag(Files.readAllBytes(REFERENCE.resolve("response-v1.bin")))
        );

    }

    @Test
    void writesEveryFieldOfABatch() {

        final FightBuffer.Segment segment = new FightBuffer.Segment(
                9,
                1,
                123_456L,
                133_456L,
                20,
                3,
                0x8000_0000_0000_0001L,
                767,
                768,
                new byte[] {1, 2, 3}
        );
        final UUID player = UUID.fromString("00112233-4455-6677-8899-aabbccddeeff");
        final UUID session = new UUID(-1L, 5L);

        final CaptureBatch batch = CaptureBatch.getRootAsCaptureBatch(ByteBuffer.wrap(BatchCodec.encode(
                new FightBuffer.Batch(4, true, segment, List.of(segment)),
                player,
                session,
                7,
                40L
        )));

        assertEquals(BatchCodec.SCHEMA, batch.schema());
        assertEquals(1, batch.eventsFormat());
        assertEquals(session, new UUID(batch.session().high(), batch.session().low()));
        assertEquals(player, new UUID(batch.player().high(), batch.player().low()));
        assertEquals(7L, batch.seq());
        assertEquals(767, batch.serverProtocol());
        assertEquals(768, batch.clientProtocol());
        assertEquals(BatchCodec.PROFILE_B, batch.profile());
        assertEquals(0x8000_0000_0000_0001L, batch.signals());
        assertEquals(40L, batch.dropped());
        assertEquals(4L, batch.fight());
        assertEquals(true, batch.last());
        assertEquals(20, batch.ticks());
        assertEquals(1, batch.segmentsLength());
        assertEquals(9L, batch.segments(0).index());
        assertEquals(123_456L, batch.segments(0).start());
        assertEquals(3, batch.segments(0).flags());
        assertEquals(3, batch.segments(0).dataLength());
        assertEquals(2, batch.segments(0).data(1));

    }

    @ParameterizedTest
    @CsvSource({
            "754, 754, 3",
            "767, 754, 3",
            "754, 767, 3",
            "767, 767, 2",
            "755, 0, 2",
            "768, 767, 2",
            "767, 768, 2",
            "768, 0, 2",
            "768, 768, 1",
            "775, 775, 1"
    })
    void theProfileFollowsTheWeakerSide(
            final int server,
            final int client,
            final int profile
    ) {

        assertEquals(profile, BatchCodec.profile(server, client));

    }

    @Test
    void readsAFlagOnlyWhenTheSiteAsksToShowIt() {

        assertEquals(new BatchCodec.Flag("case-1", 2), BatchCodec.flag(response(Mode.Notify)));
        assertEquals(new BatchCodec.Flag("case-1", 2), BatchCodec.flag(response(Mode.Strict)));
        assertNull(BatchCodec.flag(response(Mode.Silent)));
        assertNull(BatchCodec.flag(response(255)));
        assertNull(BatchCodec.flag(new byte[0]));
        assertNull(BatchCodec.flag(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}));

    }

    private static byte @NotNull [] response(final int mode) {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int caseId = builder.createString("case-\n\u0085\u2028\u20291");
        Flag.startFlag(builder);
        Flag.addCaseId(builder, caseId);
        Flag.addLevel(builder, 2);
        final int flag = Flag.endFlag(builder);
        CaptureResponse.startCaptureResponse(builder);
        CaptureResponse.addSchema(builder, BatchCodec.SCHEMA);
        CaptureResponse.addMode(builder, mode);
        CaptureResponse.addFlag(builder, flag);
        builder.finish(CaptureResponse.endCaptureResponse(builder));
        return builder.sizedByteArray();

    }

}
