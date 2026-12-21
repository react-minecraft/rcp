package com.g4vrk.react.inference.model;

import com.g4vrk.react.inference.config.ActionsConfig;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Display names and status badges are independent of the model identities.
 */
final class ModelIdTest {

    @Test
    void keepsProtocolIdentitiesSeparateFromDisplayNames() {

        assertEquals("flower/baseline", ModelId.FLOWER_BASELINE.identity());
        assertEquals("flower/ultra", ModelId.FLOWER_ULTRA.identity());
        assertEquals("vector/preview", ModelId.VECTOR_PREVIEW.identity());
        assertEquals("React Neuron 2.0", ModelId.FLOWER_BASELINE.displayName());
        assertEquals("React Layer 2.0", ModelId.FLOWER_ULTRA.displayName());
        assertEquals("React Mind 1.0", ModelId.VECTOR_PREVIEW.displayName());

    }

    @Test
    void showsPreviewBadgeOnlyInUserFacingText() {

        final ActionsConfig.TextSet texts = new ActionsConfig.TextSet("", "", "{model}", "- {model}", ", ", "", null);

        assertEquals("React Mind 1.0 [Preview]", texts.status(true, Set.of(ModelId.VECTOR_PREVIEW)));
        assertEquals("- React Mind 1.0 [Preview]", texts.describe(Map.of(ModelId.VECTOR_PREVIEW, false)));
        assertEquals("React Layer 2.0", texts.status(true, Set.of(ModelId.FLOWER_ULTRA)));

    }

}
