package com.g4vrk.react.inference.model.flower.protocol;

import com.g4vrk.react.api.rcp.player.RotationSample;
import com.g4vrk.react.inference.model.ModelAnswer;
import com.g4vrk.react.inference.model.flower.protocol.schema.FlowerRequest;
import com.g4vrk.react.inference.model.flower.protocol.schema.FlowerResponse;
import com.google.flatbuffers.FlatBufferBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers Flower request layout and legacy and versioned response validation.
 */
class FlowerCodecTest {

    private static final String RUN_ID = "flower-run-7";

    @Test
    void writesRotationsInSchemaOrder() {

        final float[] rotation = {1F, 2F, 3F, 4F, 5F, 6F, 7F, 8F};
        final FlowerRequest request = FlowerRequest.getRootAsFlowerRequest(
                ByteBuffer.wrap(FlowerCodec.encodeRequest(rotation, "Steve", null)));

        final float[] values = new float[request.framesLength()];
        for (int i = 0; i < values.length; i++) {
            values[i] = request.frames(i);
        }
        /*
         * In: pitch, yaw, deltas, jerks, gcd errors. Out: yaw (x) first in every pair.
         */
        assertArrayEquals(new float[]{2, 1, 4, 3, 6, 5, 8, 7}, values);
        assertEquals("Steve", request.playerName());
        assertNull(request.token());

    }

    @Test
    void readsVersionedPredictionAndRejectsOtherBuffers() {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int runId = builder.createString("flower-run-42");
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.createFlowerResponse(
                builder, 2, .75, .8, runId));
        final ModelAnswer answer = FlowerCodec.decodeAnswer(builder.sizedByteArray());
        assertEquals(.75, answer.probability());
        assertEquals(.8, answer.threshold());
        assertEquals("flower-run-42", answer.runId());

        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer("{\"p\":1}".getBytes()));
        final FlatBufferBuilder invalid = new FlatBufferBuilder();
        FlowerResponse.finishFlowerResponseBuffer(invalid, FlowerResponse.createFlowerResponse(invalid, 1.5));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(invalid.sizedByteArray()));

    }

    @Test
    void acceptsLegacyProbabilityOnlyResponse() {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.createFlowerResponse(builder, .75));
        final ModelAnswer answer = FlowerCodec.decodeAnswer(builder.sizedByteArray());
        assertEquals(.75, answer.probability());
        assertTrue(Double.isNaN(answer.threshold()));
        assertNull(answer.runId());

    }

    @Test
    void distinguishesLegacyZeroFromAMissingTable() {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.createFlowerResponse(builder, 0.0D));
        final byte[] valid = builder.sizedByteArray();
        assertEquals(0.0D, FlowerCodec.decodeAnswer(valid).probability());

        final ByteBuffer malformed = ByteBuffer.wrap(valid.clone()).order(ByteOrder.LITTLE_ENDIAN);
        malformed.putInt(malformed.getInt(0), 0);
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(malformed.array()));
        malformed.putInt(0, 0);
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(malformed.array()));

    }

    @Test
    void decodesBackendSharedFixture() throws IOException {

        final byte[] encoded;
        try (final InputStream input = FlowerCodecTest.class.getResourceAsStream("/protocol/flower-response-v2.b64")) {
            if (input == null) {
                throw new IllegalStateException("FLOWER fixture is missing");
            }
            encoded = Base64.getDecoder().decode(new String(input.readAllBytes(), StandardCharsets.US_ASCII).strip());
        }
        final ModelAnswer answer = FlowerCodec.decodeAnswer(encoded);
        assertEquals(.73456D, answer.probability());
        assertEquals(.93D, answer.threshold());
        assertEquals("shared-flower-run", answer.runId());

    }

    @Test
    void rejectsNonFiniteRotations() {

        final float[] rotation = {Float.NaN, 0F, 0F, 0F, 0F, 0F, 0F, 0F};
        assertThrows(
                IllegalArgumentException.class,
                () -> FlowerCodec.encodeRequest(rotation, "Steve", null)
        );

    }

    @Test
    void rejectsPartialSamplesAndOmitsBlankTokens() {

        final float[] partial = new float[RotationSample.STRIDE + 1];
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.encodeRequest(partial, "Steve", null));

        final float[] whole = new float[RotationSample.STRIDE * 2];
        assertNull(request(FlowerCodec.encodeRequest(whole, "Steve", " ")).token());
        assertEquals("rx_token", request(FlowerCodec.encodeRequest(whole, "Steve", "rx_token")).token());
        assertEquals(0, request(FlowerCodec.encodeRequest(new float[0], "Steve", null)).framesLength());

    }

    @Test
    void rejectsShortBodiesAndProbabilitiesOutsideTheUnitInterval() {

        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(Arrays.copyOf(versioned(.5, .6, RUN_ID), 11)));

        assertEquals(0.0, FlowerCodec.decodeAnswer(versioned(0.0, .6, RUN_ID)).probability());
        assertEquals(1.0, FlowerCodec.decodeAnswer(versioned(1.0, .6, RUN_ID)).probability());
        for (final double probability : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -Double.MIN_VALUE, Math.nextUp(1.0)}) {
            assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(probability, .6, RUN_ID)));
        }

    }

    @Test
    void rejectsInconsistentVersionedMetadata() {

        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(response(1, .5, .6, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(response(3, .5, .6, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, -0.01, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, Math.nextUp(1.0), RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, Double.NaN, RUN_ID)));


    }

    @Test
    void ignoresRetiredDeploymentSlots() {

        final ModelAnswer expected = new ModelAnswer(.5, .6, RUN_ID);
        assertEquals(expected, FlowerCodec.decodeAnswer(versioned(.5, .6, RUN_ID)));
        for (final int mode : new int[] {0, 1, 2}) {
            for (final boolean enforcement : new boolean[] {false, true}) {
                assertEquals(expected, FlowerCodec.decodeAnswer(withRetiredSlots(mode, enforcement)));
            }
        }

    }

    @Test
    void runIdentifiersAreOptionalBoundedAndPrintable() {

        assertNull(FlowerCodec.decodeAnswer(versioned(.5, .6, null)).runId());
        final String longest = "r".repeat(1024);
        assertEquals(longest, FlowerCodec.decodeAnswer(versioned(.5, .6, longest)).runId());

        for (final String runId : new String[] {"r".repeat(1025), "з".repeat(513), "", "  ", "run\t42", "run\u009f42"}) {
            assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, runId)));
        }

    }

    @Test
    void truncatedOrCorruptedResponsesFailOnlyAsIllegalArgument() {

        final byte[] valid = versioned(.5, .6, RUN_ID);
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

    private static void decodeOrReject(final byte @NotNull [] body) {

        try {
            FlowerCodec.decodeAnswer(body);
        } catch (final IllegalArgumentException ignored) {
            /*
             * Rejection is the expected outcome; any other exception fails the test.
             */
        }

    }

    private static @NotNull FlowerRequest request(final byte @NotNull [] encoded) {

        return FlowerRequest.getRootAsFlowerRequest(ByteBuffer.wrap(encoded));

    }

    private static byte @NotNull [] versioned(
            final double probability,
            final double threshold,
            final @Nullable String runId
    ) {

        return response(2, probability, threshold, runId);

    }

    private static byte @NotNull [] response(
            final int schemaVersion,
            final double probability,
            final double threshold,
            final @Nullable String runId
    ) {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int runIdOffset = runId == null ? 0 : builder.createString(runId);
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.createFlowerResponse(
                builder, schemaVersion, probability, threshold, runIdOffset));
        return builder.sizedByteArray();

    }

    private static byte @NotNull [] withRetiredSlots(
            final int mode,
            final boolean enforcement
    ) {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int runIdOffset = builder.createString(RUN_ID);
        FlowerResponse.startFlowerResponse(builder);
        FlowerResponse.addCheatProbability(builder, .5);
        FlowerResponse.addSchemaVersion(builder, 2);
        FlowerResponse.addDecisionThreshold(builder, .6);
        builder.addByte(3, (byte) mode, (byte) 0xFF);
        builder.addBoolean(4, enforcement, !enforcement);
        FlowerResponse.addRunId(builder, runIdOffset);
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.endFlowerResponse(builder));
        return builder.sizedByteArray();

    }

}
