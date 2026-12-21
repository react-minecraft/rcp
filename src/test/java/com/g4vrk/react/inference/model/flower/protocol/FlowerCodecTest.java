package com.g4vrk.react.inference.model.flower.protocol;

import com.g4vrk.react.api.rcp.player.RotationSample;
import com.g4vrk.react.inference.model.ModelAnswer;
import com.g4vrk.react.inference.model.flower.protocol.schema.FlowerRequest;
import com.g4vrk.react.inference.model.flower.protocol.schema.FlowerResponse;
import com.google.flatbuffers.FlatBufferBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                builder, 2, .75, .8, 0, false, runId));
        final ModelAnswer answer = FlowerCodec.decodeAnswer(builder.sizedByteArray());
        assertEquals(.75, answer.probability());
        assertEquals(.8, answer.threshold());
        assertFalse(answer.enforcement());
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
        assertFalse(answer.enforcement());
        assertTrue(Double.isNaN(answer.threshold()));
        assertNull(answer.runId());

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
        assertFalse(answer.enforcement());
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
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(Arrays.copyOf(versioned(.5, .6, 0, false, RUN_ID), 11)));

        assertEquals(0.0, FlowerCodec.decodeAnswer(versioned(0.0, .6, 0, false, RUN_ID)).probability());
        assertEquals(1.0, FlowerCodec.decodeAnswer(versioned(1.0, .6, 0, false, RUN_ID)).probability());
        for (final double probability : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -Double.MIN_VALUE, Math.nextUp(1.0)}) {
            assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(probability, .6, 0, false, RUN_ID)));
        }

    }

    @Test
    void rejectsInconsistentVersionedMetadata() {

        final ModelAnswer enforce = FlowerCodec.decodeAnswer(versioned(.5, 1.0, 1, true, RUN_ID));
        assertTrue(enforce.enforcement());
        assertEquals(1.0, enforce.threshold());

        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(response(1, .5, .6, 0, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(response(3, .5, .6, 0, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, 2, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, 0xFF, true, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, 1, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, 0, true, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, -0.01, 0, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, Math.nextUp(1.0), 0, false, RUN_ID)));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, Double.NaN, 0, false, RUN_ID)));

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        FlowerResponse.startFlowerResponse(builder);
        FlowerResponse.addCheatProbability(builder, .5);
        FlowerResponse.addSchemaVersion(builder, 2);
        FlowerResponse.addDecisionThreshold(builder, .6);
        FlowerResponse.addDeploymentMode(builder, 0);
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.endFlowerResponse(builder));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(builder.sizedByteArray()));

    }

    @Test
    void runIdentifiersAreOptionalBoundedAndPrintable() {

        assertNull(FlowerCodec.decodeAnswer(versioned(.5, .6, 0, false, null)).runId());
        final String longest = "r".repeat(1024);
        assertEquals(longest, FlowerCodec.decodeAnswer(versioned(.5, .6, 0, false, longest)).runId());

        for (final String runId : new String[] {"r".repeat(1025), "з".repeat(513), "", "  ", "run\t42", "run\u009f42"}) {
            assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(versioned(.5, .6, 0, false, runId)));
        }

    }

    @Test
    void truncatedOrCorruptedResponsesFailOnlyAsIllegalArgument() {

        final byte[] valid = versioned(.5, .6, 1, true, RUN_ID);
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
            final int mode,
            final boolean enforcement,
            final @Nullable String runId
    ) {

        return response(2, probability, threshold, mode, enforcement, runId);

    }

    private static byte @NotNull [] response(
            final long schemaVersion,
            final double probability,
            final double threshold,
            final int mode,
            final boolean enforcement,
            final @Nullable String runId
    ) {

        final FlatBufferBuilder builder = new FlatBufferBuilder();
        final int runIdOffset = runId == null ? 0 : builder.createString(runId);
        FlowerResponse.finishFlowerResponseBuffer(builder, FlowerResponse.createFlowerResponse(
                builder, schemaVersion, probability, threshold, mode, enforcement, runIdOffset));
        return builder.sizedByteArray();

    }

}
