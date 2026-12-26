package com.g4vrk.react.inference.capture;

import com.g4vrk.react.inference.capture.protocol.schema.CaptureBatch;
import com.g4vrk.react.inference.capture.protocol.schema.CaptureResponse;
import com.g4vrk.react.inference.capture.protocol.schema.Id128;
import com.g4vrk.react.inference.capture.protocol.schema.Mode;
import com.g4vrk.react.inference.capture.protocol.schema.Segment;
import com.google.flatbuffers.FlatBufferBuilder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The FlatBuffers form of the batches and answers, see {@code protocol/capture}.
 */
final class BatchCodec {

    static final int SCHEMA = 1;
    static final int WIRE_LIMIT = 64 * 1024;

    static final int PROFILE_A = 1;
    static final int PROFILE_B = 2;
    static final int PROFILE_C = 3;

    private static final int PROTOCOL_1_17 = 755;
    private static final int PROTOCOL_1_21_2 = 768;

    private BatchCodec() {

    }

    /**
     * @return the uncompressed request
     */
    static byte @NotNull [] encode(
            final FightBuffer.@NotNull Batch batch,
            final @NotNull UUID player,
            final @NotNull UUID session,
            final int seq,
            final long dropped
    ) {

        final FlatBufferBuilder builder = new FlatBufferBuilder(batch.bytes() + 512);
        final List<FightBuffer.Segment> segments = batch.segments();
        final int[] offsets = new int[segments.size()];
        for (int index = 0; index < offsets.length; index++) {
            final FightBuffer.Segment segment = segments.get(index);
            final int data = builder.createByteVector(segment.data());
            offsets[index] = Segment.createSegment(builder, segment.index(), segment.start(), segment.flags(), data);
        }
        final int vector = CaptureBatch.createSegmentsVector(builder, offsets);
        final FightBuffer.Segment latest = batch.latest();

        CaptureBatch.startCaptureBatch(builder);
        CaptureBatch.addSchema(builder, SCHEMA);
        CaptureBatch.addEventsFormat(builder, latest.format());
        CaptureBatch.addSession(builder, id(builder, session));
        CaptureBatch.addSeq(builder, Integer.toUnsignedLong(seq));
        CaptureBatch.addPlayer(builder, id(builder, player));
        CaptureBatch.addServerProtocol(builder, latest.serverProtocol());
        CaptureBatch.addClientProtocol(builder, latest.clientProtocol());
        CaptureBatch.addProfile(builder, profile(latest.serverProtocol(), latest.clientProtocol()));
        CaptureBatch.addSignals(builder, latest.signals());
        CaptureBatch.addDropped(builder, Math.min(dropped, 0xFFFF_FFFFL));
        CaptureBatch.addFight(builder, batch.fight());
        CaptureBatch.addLast(builder, batch.last());
        CaptureBatch.addTicks(builder, Math.min(batch.ticks(), 0xFFFF));
        CaptureBatch.addSegments(builder, vector);
        builder.finish(CaptureBatch.endCaptureBatch(builder));
        return builder.sizedByteArray();

    }

    static byte @NotNull [] gzip(final byte @NotNull [] raw) {

        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(raw.length / 2 + 64);
        try (final GZIPOutputStream output = new GZIPOutputStream(bytes)) {
            output.write(raw);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();

    }

    /**
     * How complete the signals of a server and client pair are. An unknown client (0) follows the server.
     */
    static int profile(
            final int serverProtocol,
            final int clientProtocol
    ) {

        final int client = clientProtocol == 0 ? serverProtocol : clientProtocol;
        if (serverProtocol < PROTOCOL_1_17 || client < PROTOCOL_1_17) {
            return PROFILE_C;
        }
        return serverProtocol >= PROTOCOL_1_21_2 && clientProtocol >= PROTOCOL_1_21_2 ? PROFILE_A : PROFILE_B;

    }

    /**
     * @return the flag the answer asks to show, or null when there is none or the answer is unreadable
     */
    static @Nullable Flag flag(final byte @NotNull [] body) {

        try {
            final CaptureResponse response = CaptureResponse.getRootAsCaptureResponse(ByteBuffer.wrap(body));
            final int mode = response.mode();
            if (response.schema() != SCHEMA || (mode != Mode.Notify && mode != Mode.Strict)) {
                return null;
            }
            final var flag = response.flag();
            if (flag == null) {
                return null;
            }
            final String caseId = flag.caseId();
            return caseId == null ? null : new Flag(caseId.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]", ""), flag.level());
        } catch (final RuntimeException exception) {
            return null;
        }

    }

    private static int id(
            final @NotNull FlatBufferBuilder builder,
            final @NotNull UUID id
    ) {

        return Id128.createId128(builder, id.getMostSignificantBits(), id.getLeastSignificantBits());

    }

    record Flag(
            @NotNull String caseId,
            int level
    ) {
    }

}
