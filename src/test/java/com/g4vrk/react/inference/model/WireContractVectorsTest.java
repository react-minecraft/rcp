package com.g4vrk.react.inference.model;

import com.g4vrk.react.inference.model.flower.protocol.FlowerCodec;
import com.g4vrk.react.inference.model.vector.model.AimFrame;
import com.g4vrk.react.inference.model.vector.model.VectorFeature;
import com.g4vrk.react.inference.model.vector.protocol.FrameCodec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Pins the RCP side of the wire contract against the vectors shared with backend-split.
 *
 * <p>The same file is checked by the Rust gateway ({@code crates/react-raw-wire/tests/contract.rs})
 * and the Python reference codecs, so the Java encoders and decoders cannot drift from them
 * silently.</p>
 */
class WireContractVectorsTest {

    private static final String VECTORS_RESOURCE = "/protocol/contract-vectors.txt";
    private static final Path SIBLING_VECTORS = Path.of("..", "backend-split", "shared", "protocol", "contract-vectors.txt");

    private static Map<String, String> vectors;

    @BeforeAll
    static void loadVectors() throws IOException {

        final Map<String, String> parsed = new HashMap<>();
        for (final String line : readResource().split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            final int separator = line.indexOf('=');
            assertNull(parsed.put(line.substring(0, separator), line.substring(separator + 1)), line);
        }
        vectors = parsed;

    }

    @Test
    void schemaFilesMatchContractVectors() throws IOException {

        assertEquals(vector("fbs.flower_request"), normalizeSchema(Path.of("protocol", "flower", "request.fbs")));
        assertEquals(vector("fbs.flower_response"), normalizeSchema(Path.of("protocol", "flower", "response.fbs")));
        assertEquals(vector("fbs.vector_request"), normalizeSchema(Path.of("protocol", "vector", "request.fbs")));
        assertEquals(vector("fbs.vector_response"), normalizeSchema(Path.of("protocol", "vector", "response.fbs")));

    }

    @Test
    void vectorSchemaIdentityMatchesContractVectors() throws NoSuchAlgorithmException {

        final List<String> names = new ArrayList<>(List.of(AimFrame.BASE_HEADER.split(",")));
        final String[] columns = VectorFeature.csvColumns().split(",");
        for (final VectorFeature feature : VectorFeature.values()) {
            if (feature != VectorFeature.PLAYER_PING) {
                names.add(columns[feature.ordinal()]);
            }
        }
        final StringJoiner json = new StringJoiner(",", "[", "]");
        for (final String name : names) {
            json.add('"' + name + '"');
        }
        final byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(json.toString().getBytes(StandardCharsets.UTF_8));

        assertEquals(vector("schema.vector.hash"), hex(digest));
        assertEquals(vector("schema.vector.hash"), FrameCodec.SCHEMA_HASH);
        assertEquals(vector("schema.vector.version"), Integer.toString(FrameCodec.SCHEMA_VERSION));
        assertEquals(vector("schema.vector.channels"), Integer.toString(AimFrame.INFERENCE_FEATURE_COUNT));
        assertEquals(AimFrame.INFERENCE_FEATURE_COUNT, names.size());

    }

    @Test
    void flowerRequestMatchesContractVector() {

        final float[] rotation = {1.0F, 2.0F, -0.5F, 4.0F, 0.125F, 0.0F, -3.0F, 8.0F};

        assertEquals(vector("gafq.java"), hex(FlowerCodec.encodeRequest(rotation, "Steve", "tok")));

    }

    @Test
    void vectorBatchMatchesContractVector() {

        final float[] first = new float[VectorFeature.COUNT];
        first[VectorFeature.ROTATION_PRESENT.ordinal()] = 1.0F;
        first[VectorFeature.PITCH.ordinal()] = 12.5F;
        final float[] second = new float[VectorFeature.COUNT];
        second[VectorFeature.PITCH.ordinal()] = 10.0F;
        second[VectorFeature.HELD_ITEM_CLASS.ordinal()] = 3.0F;
        second[VectorFeature.PLAYER_PING.ordinal()] = 50.0F;
        final AimFrame[] frames = {
                new AimFrame(1.5F, -0.25F, 0.5F, -0.125F, 0.25F, 2.0F, 0.0F, 0.0F, first),
                new AimFrame(-2.25F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, second)
        };

        assertEquals(vector("gaiq.java.batch6"), hex(FrameCodec.encodeBatch(frames, "Steve", "tok")));

    }

    @Test
    void decodesRustVectorResponses() {

        final FrameCodec.Prediction enforce = FrameCodec.decodePrediction(bytes("gaib.rust.enforce"));
        final FrameCodec.Prediction observe = FrameCodec.decodePrediction(bytes("gaib.rust.observe"));

        assertEquals(new FrameCodec.Prediction(0.75D, 0.6D, true, "contract-run"), enforce);
        assertEquals(new FrameCodec.Prediction(0.25D, 0.6D, false, "contract-run"), observe);
        assertEquals(0.75D, FrameCodec.decodeResponse(bytes("gaib.rust.enforce")));

    }

    @Test
    void decodesFlowerResponsesThatCarryEnforcement() {

        assertEquals(new ModelAnswer(0.75D, 0.6D, true, "contract-run"), FlowerCodec.decodeAnswer(bytes("gafr.rust.enforce")));
        assertEquals(new ModelAnswer(0.25D, 0.6D, false, "contract-run"), FlowerCodec.decodeAnswer(bytes("gafr.python.observe")));

    }

    /**
     * Pins the mismatches listed in the "Запросы" sections of PLAN-backend.md and PLAN-plugin.md.
     *
     * <p>The Rust gateway omits {@code enforcement_enabled} when it is false and writes empty run
     * identifiers verbatim; RCP rejects both. Flip these assertions only together with the
     * vectors once one side changes.</p>
     */
    @Test
    void rejectsRustResponsesWithKnownMismatches() {

        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(bytes("gafr.rust.observe")));
        assertThrows(IllegalArgumentException.class, () -> FlowerCodec.decodeAnswer(bytes("gafr.rust.empty-run-id")));
        assertThrows(IllegalArgumentException.class, () -> FrameCodec.decodePrediction(bytes("gaib.rust.empty-run-id")));

    }

    @Test
    void backendCopyOfTheVectorsIsIdentical() throws IOException {

        assumeTrue(Files.exists(SIBLING_VECTORS), "no sibling backend-split checkout");

        assertEquals(readResource(), Files.readString(SIBLING_VECTORS).replace("\r\n", "\n"));

    }

    private static @NotNull String readResource() throws IOException {

        try (final InputStream input = WireContractVectorsTest.class.getResourceAsStream(VECTORS_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("Contract vectors are missing");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }

    }

    private static @NotNull String vector(final @NotNull String key) {

        final String value = vectors.get(key);
        if (value == null) {
            throw new IllegalStateException("Missing contract vector " + key);
        }
        return value;

    }

    private static byte @NotNull [] bytes(final @NotNull String key) {

        final String hex = vector(key);
        final byte[] out = new byte[hex.length() / 2];
        for (int index = 0; index < out.length; index++) {
            out[index] = (byte) Integer.parseInt(hex.substring(2 * index, 2 * index + 2), 16);
        }
        return out;

    }

    private static @NotNull String hex(final byte @NotNull [] bytes) {

        final StringBuilder out = new StringBuilder(bytes.length * 2);
        for (final byte value : bytes) {
            out.append(Character.forDigit((value >> 4) & 0xF, 16)).append(Character.forDigit(value & 0xF, 16));
        }
        return out.toString();

    }

    private static @NotNull String normalizeSchema(final @NotNull Path schema) throws IOException {

        final StringJoiner tokens = new StringJoiner(" ");
        for (final String line : Files.readAllLines(schema, StandardCharsets.UTF_8)) {
            final int comment = line.indexOf("//");
            final String code = (comment < 0 ? line : line.substring(0, comment)).strip();
            if (code.isEmpty() || code.startsWith("namespace ")) {
                continue;
            }
            for (final String token : code.split("\\s+")) {
                tokens.add(token);
            }
        }
        return tokens.toString();

    }

}
