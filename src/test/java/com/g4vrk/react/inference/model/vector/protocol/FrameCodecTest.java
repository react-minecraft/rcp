package com.g4vrk.react.inference.model.vector.protocol;

import com.g4vrk.react.inference.model.vector.model.AimFrame;
import com.g4vrk.react.inference.model.vector.model.VectorFeature;
import com.g4vrk.react.inference.model.vector.protocol.schema.InferenceRequest;
import com.g4vrk.react.inference.model.vector.protocol.schema.InferenceResponse;
import com.google.flatbuffers.FlatBufferBuilder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers Vector request fields and the bounds a GAIB response must meet before RCP trusts it.
 */
class FrameCodecTest {

    private static final String RUN_ID = "vector-run-7";

    @Test
    void writesRequestIdentityAndOmitsBlankTokens() {

        final AimFrame[] frames = {frame(0.5F), frame(-0.25F), frame(0.125F)};

        final InferenceRequest request = request(FrameCodec.encodeRequest(frames, "Steve", "rx_token"));
        assertEquals("rx_token", request.token());
        assertEquals("Steve", request.playerName());
        assertEquals(3L, request.frameCount());
        assertEquals(3 * AimFrame.INFERENCE_FEATURE_COUNT, request.featuresLength());
        assertEquals(2L, request.modelId());
        assertEquals(FrameCodec.SCHEMA_VERSION, request.schemaVersion());
        assertEquals(FrameCodec.SCHEMA_HASH, request.schemaHash());
        assertTrue(request.supportsObservation());
        assertEquals(0.5F, request.features(0));
        assertEquals(-0.25F, request.features(AimFrame.INFERENCE_FEATURE_COUNT));

        assertNull(request(FrameCodec.encodeRequest(frames, "Steve", null)).token());
        assertNull(request(FrameCodec.encodeRequest(frames, "Steve", " \t")).token());
        assertEquals("Unknown", request(FrameCodec.encodeRequest(frames)).playerName());

    }

    @Test
    void rejectsEmptyAndNonFiniteFrames() {

        assertThrows(IllegalArgumentException.class, () -> FrameCodec.encodeRequest(new AimFrame[0]));
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.encodeBatch(new AimFrame[0]));

        final AimFrame[] nan = {frame(0.5F), frame(Float.NaN)};
        final AimFrame[] infinite = {frame(Float.POSITIVE_INFINITY)};
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.encodeRequest(nan));
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.encodeBatch(infinite));

    }

    @Test
    void rejectsShortForeignAndMultiItemPrefixes() {

        final byte[] valid = gaib(.25, gair(2, .25, .6, 0, false, RUN_ID));
        assertEquals(.25, FrameCodec.decodeResponse(valid));

        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodeResponse(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodeResponse(Arrays.copyOf(valid, 13)));

        final byte[] foreign = valid.clone();
        foreign[3] = 'R';
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodeResponse(foreign));

        for (final int count : new int[] {0, 2, 0xFFFF}) {
            final byte[] batch = valid.clone();
            ByteBuffer.wrap(batch).order(ByteOrder.LITTLE_ENDIAN).putShort(4, (short) count);
            assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodeResponse(batch));
        }

    }

    @Test
    void prefixProbabilityMustStayInTheUnitInterval() {

        assertEquals(0.0, FrameCodec.decodeResponse(prefix(0.0)));
        assertEquals(1.0, FrameCodec.decodeResponse(prefix(1.0)));

        final double[] invalid = {
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY,
                -Double.MIN_VALUE,
                Math.nextUp(1.0)
        };
        for (final double probability : invalid) {
            assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodeResponse(prefix(probability)));
        }

    }

    @Test
    void decodesObserveAndEnforceVerdicts() {

        final FrameCodec.Prediction observe = FrameCodec.decodePrediction(gaib(.25, gair(2, .25, .6, 0, false, RUN_ID)));
        assertEquals(new FrameCodec.Prediction(.25, .6, false, RUN_ID), observe);

        final FrameCodec.Prediction enforce = FrameCodec.decodePrediction(gaib(1.0, gair(2, 1.0, 1.0, 1, true, RUN_ID)));
        assertEquals(new FrameCodec.Prediction(1.0, 1.0, true, RUN_ID), enforce);

        final FrameCodec.Prediction runless = FrameCodec.decodePrediction(gaib(0.0, gair(2, 0.0, 0.0, 0, false, null)));
        assertEquals(new FrameCodec.Prediction(0.0, 0.0, false, ""), runless);

    }

    @Test
    void rejectsMissingPayloadAndInconsistentMetadata() {

        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodePrediction(prefix(.25)));

        final byte[] foreignPayload = gair(2, .25, .6, 0, false, RUN_ID);
        foreignPayload[7] = 'Q';
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodePrediction(gaib(.25, foreignPayload)));

        assertRejected(.25, gair(1, .25, .6, 0, false, RUN_ID));
        assertRejected(.25, gair(3, .25, .6, 0, false, RUN_ID));
        assertRejected(.25, gair(2, .25, .6, 2, false, RUN_ID));
        assertRejected(.25, gair(2, .25, .6, 0xFF, true, RUN_ID));
        assertRejected(.25, gair(2, .25, .6, 1, false, RUN_ID));
        assertRejected(.25, gair(2, .25, .6, 0, true, RUN_ID));
        assertRejected(.25, gair(2, .25, -0.01, 0, false, RUN_ID));
        assertRejected(.25, gair(2, .25, Math.nextUp(1.0), 0, false, RUN_ID));
        assertRejected(.25, gair(2, .25, Double.NaN, 0, false, RUN_ID));
        assertRejected(.25, gair(2, .5, .6, 0, false, RUN_ID));

    }

    @Test
    void runIdentifiersAreBoundedAndPrintable() {

        final String longest = "r".repeat(1024);
        assertEquals(longest, FrameCodec.decodePrediction(gaib(.25, gair(2, .25, .6, 0, false, longest))).runId());

        final String cyrillic = "з".repeat(512);
        assertEquals(cyrillic, FrameCodec.decodePrediction(gaib(.25, gair(2, .25, .6, 0, false, cyrillic))).runId());

        assertRejected(.25, gair(2, .25, .6, 0, false, "r".repeat(1025)));
        assertRejected(.25, gair(2, .25, .6, 0, false, "з".repeat(513)));
        assertRejected(.25, gair(2, .25, .6, 0, false, ""));
        assertRejected(.25, gair(2, .25, .6, 0, false, "   "));
        assertRejected(.25, gair(2, .25, .6, 0, false, "run\n7"));
        assertRejected(.25, gair(2, .25, .6, 0, false, "run\u00857"));

    }

    @Test
    void truncatedOrCorruptedResponsesFailOnlyAsIllegalArgument() {

        final byte[] valid = gaib(.25, gair(2, .25, .6, 1, true, RUN_ID));
        for (int length = 0; length < valid.length; length++) {
            decodeOrReject(Arrays.copyOf(valid, length));
        }
        for (int index = 0; index < valid.length; index++) {
            for (final int mask : new int[] {0x01, 0x80, 0xFF}) {
                final byte[] corrupted = valid.clone();
                corrupted[index] ^= (byte) mask;
                decodeOrReject(corrupted);
            }
        }

    }

    private static void assertRejected(final double prefixProbability, final byte @NotNull [] payload) {

        final byte[] body = gaib(prefixProbability, payload);
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodePrediction(body));

    }

    private static void decodeOrReject(final byte @NotNull [] body) {

        try {
            FrameCodec.decodePrediction(body);
        } catch (final IllegalArgumentException ignored) {
            /*
             * Rejection is the expected outcome; any other exception fails the test.
             */
        }

    }

    private static @NotNull AimFrame frame(final float deltaYaw) {

        final float[] vector = new float[VectorFeature.COUNT];
        vector[VectorFeature.ROTATION_PRESENT.ordinal()] = 1.0F;
        return new AimFrame(deltaYaw, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, vector);

    }

    private static @NotNull InferenceRequest request(final byte @NotNull [] encoded) {

        final ByteBuffer buffer = ByteBuffer.wrap(encoded);
        assertTrue(InferenceRequest.InferenceRequestBufferHasIdentifier(buffer));
        return InferenceRequest.getRootAsInferenceRequest(buffer);

    }

    private static byte @NotNull [] prefix(final double probability) {

        return gaib(probability, new byte[0]);

    }

    private static byte @NotNull [] gaib(final double prefixProbability, final byte @NotNull [] payload) {

        return ByteBuffer.allocate(14 + payload.length)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put("GAIB".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) 1)
                .putDouble(prefixProbability)
                .put(payload)
                .array();

    }

    private static byte @NotNull [] gair(
            final long schemaVersion,
            final double probability,
            final double threshold,
            final int mode,
            final boolean enforcement,
            final @Nullable String runId
    ) {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int runIdOffset = runId == null ? 0 : builder.createString(runId);
        InferenceResponse.finishInferenceResponseBuffer(builder, InferenceResponse.createInferenceResponse(
                builder, schemaVersion, probability, threshold, mode, enforcement, runIdOffset));
        return builder.sizedByteArray();

    }

}
