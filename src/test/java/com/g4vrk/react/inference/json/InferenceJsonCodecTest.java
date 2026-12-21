package com.g4vrk.react.inference.json;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InferenceJsonCodecTest {

    @Test
    void escapesRequestStrings() {

        final String json = InferenceJsonCodec.writeObject(
                Map.of("name", "Steve \"The Brave\"\\\n")
        );

        assertTrue(json.contains("Steve \\\"The Brave\\\"\\\\\\n"));

    }

    @Test
    void readsNestedObjectsArraysAndLiterals() {

        final Map<String, Object> response = InferenceJsonCodec.readObject(
                "{\"server\":\"Lobby\",\"models\":[{\"id\":\"flower/baseline\",\"enabled\":true},null],"
                        + "\"cheat_probability\":0.875,\"detail\":\"a\\\"b\"}");

        assertEquals("Lobby", response.get("server"));
        assertEquals(0.875D, response.get("cheat_probability"));
        assertEquals("a\"b", response.get("detail"));
        assertEquals(List.of(Map.of("id", "flower/baseline", "enabled", true)), List.of(((List<?>) response.get("models")).get(0)));
        assertNull(((List<?>) response.get("models")).get(1));

    }

    @Test
    void rejectsMalformedJsonAndTrailingContent() {

        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject("{\"probability\":}"));
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject("[1,2,3]"));
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject("{\"probability\":0.5} trailing"));

    }

    @Test
    void rejectsNonFiniteNumbers() {

        assertThrows(
                IllegalArgumentException.class,
                () -> InferenceJsonCodec.writeObject(Map.of("value", Double.NaN))
        );

    }

    @Test
    void writesNestedMapsAndListsSymmetrically() {

        final Map<String, Object> source = new LinkedHashMap<>();
        source.put("server", "Lobby");
        source.put("models", List.of(
                Map.of("id", "flower/baseline", "enabled", true),
                Map.of("id", "vector/preview", "enabled", false)
        ));
        source.put("nullable", Arrays.asList("a", null, 3.5D));

        final String json = InferenceJsonCodec.writeObject(source);
        final Map<String, Object> parsed = InferenceJsonCodec.readObject(json);

        assertEquals("Lobby", parsed.get("server"));
        assertEquals(
                List.of(
                        Map.of("id", "flower/baseline", "enabled", true),
                        Map.of("id", "vector/preview", "enabled", false)
                ),
                parsed.get("models")
        );
        assertEquals("a", ((List<?>) parsed.get("nullable")).get(0));
        assertNull(((List<?>) parsed.get("nullable")).get(1));
        assertEquals(3.5D, ((List<?>) parsed.get("nullable")).get(2));

    }

    @Test
    void rejectsIncompleteDocumentsAndStructures() {

        final String[] malformed = {
                "",
                "   ",
                "{",
                "{\"a\"",
                "{\"a\" 1}",
                "{\"a\":1,}",
                "{\"a\":[1,]}",
                "{\"a\":[1 2]}",
                "{1:2}",
                "{\"a\":tru}",
                "{\"a\":nul}",
                "{\"a\":truex}",
                "\"text\"",
                "null"
        };
        for (final String json : malformed) {
            assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject(json), json);
        }

    }

    @Test
    void numbersFollowTheJsonGrammar() {

        assertEquals(0.0D, InferenceJsonCodec.readObject("{\"n\":-0}").get("n"));
        assertEquals(0.01D, InferenceJsonCodec.readObject("{\"n\":1E-2}").get("n"));
        assertEquals(250.0D, InferenceJsonCodec.readObject("{\"n\":2.5e+2}").get("n"));
        assertEquals(0.0D, InferenceJsonCodec.readObject("{\"n\":1e-400}").get("n"));

        for (final String number : new String[] {"01", "-", "1.", ".5", "1e", "1e+", "+1", "1e400", "-1e400", "0x10"}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> InferenceJsonCodec.readObject("{\"n\":" + number + "}"),
                    number
            );
        }

    }

    @Test
    void stringsDecodeEscapesAndRejectRawControlCharacters() {

        final Map<String, Object> parsed = InferenceJsonCodec.readObject(
                "{\"s\":\"\\u0041\\/\\b\\f\\r\\t\\ud83d\\ude00\"}");
        assertEquals("A/\b\f\r\t\uD83D\uDE00", parsed.get("s"));

        final String[] malformed = {
                "{\"s\":\"a\u0001b\"}",
                "{\"s\":\"a\tb\"}",
                "{\"s\":\"\\x\"}",
                "{\"s\":\"\\u12\"}",
                "{\"s\":\"\\u12G4\"}",
                "{\"s\":\"unterminated}",
                "{\"s\":\"\\"
        };
        for (final String json : malformed) {
            assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject(json), json);
        }

    }

    @Test
    void deepNestingIsRejectedWithoutExhaustingTheStack() {

        assertEquals(1, InferenceJsonCodec.readObject("{\"a\":" + "[".repeat(16) + "]".repeat(16) + "}").size());

        final String deep = "{\"a\":" + "[".repeat(10_000) + "]".repeat(10_000) + "}";
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.readObject(deep));

        Map<String, Object> nested = Map.of();
        for (int depth = 0; depth < 100; depth++) {
            nested = Map.of("a", nested);
        }
        final Map<String, Object> tooDeep = nested;
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.writeObject(tooDeep));

    }

    @Test
    void writerEscapesControlCharactersAndRejectsUnsupportedValues() {

        final String json = InferenceJsonCodec.writeObject(Map.of("s", "\u0001\b\f\r\t"));
        assertEquals("{\"s\":\"\\u0001\\b\\f\\r\\t\"}", json);
        assertEquals("\u0001\b\f\r\t", InferenceJsonCodec.readObject(json).get("s"));
        assertEquals("{\"n\":5}", InferenceJsonCodec.writeObject(Map.of("n", 5)));

        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.writeObject(Map.of("m", Map.of(1, "x"))));
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.writeObject(Map.of("v", new Object())));
        assertThrows(IllegalArgumentException.class, () -> InferenceJsonCodec.writeObject(Map.of("v", Float.POSITIVE_INFINITY)));

    }

}
