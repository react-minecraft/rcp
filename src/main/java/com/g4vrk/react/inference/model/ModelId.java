package com.g4vrk.react.inference.model;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The models a server can run; each one is enabled on the server's page on the site.
 */
@ApiStatus.NonExtendable
public enum ModelId {

    /**
     * @deprecated Use {@link #NEURON}. The enum name remains stable for switches and serialization.
     */
    @Deprecated
    FLOWER_BASELINE("neuron", "flower", "baseline", "React Neuron 2.0", 40, 10),

    /**
     * @deprecated Use {@link #LAYER}. The enum name remains stable for switches and serialization.
     */
    @Deprecated
    FLOWER_ULTRA("layer", "flower", "ultra", "React Layer 2.0", 40, 10),

    /**
     * @deprecated Use {@link #MIND}. The enum name remains stable for switches and serialization.
     */
    @Deprecated
    VECTOR_PREVIEW("mind", "vector", "preview", "React Mind 1.0", 64, 32);

    /**
     * Canonical reference for {@code neuron}.
     */
    public static final ModelId NEURON = FLOWER_BASELINE;

    /**
     * Canonical reference for {@code layer}.
     */
    public static final ModelId LAYER = FLOWER_ULTRA;

    /**
     * Canonical reference for {@code mind}.
     */
    public static final ModelId MIND = VECTOR_PREVIEW;

    private final String identity;
    private final String legacyIdentity;

    private final String family;
    private final String modelName;
    private final String displayName;
    private final int window;
    private final int step;

    ModelId(
            final @NotNull String identity,
            final @NotNull String family,
            final @NotNull String modelName,
            final @NotNull String displayName,
            final int window,
            final int step
    ) {

        this.identity = identity;
        this.legacyIdentity = family + "/" + modelName;
        this.family = family;
        this.modelName = modelName;
        this.displayName = displayName;
        this.window = window;
        this.step = step;

    }

    /**
     * Family sent to servers using the original two-part model key.
     */
    public @NotNull String family() {

        return family;

    }

    /**
     * Model name within the legacy family.
     */
    public @NotNull String modelName() {

        return modelName;

    }

    /**
     * User-facing name including the model version.
     */
    public @NotNull String displayName() {

        return displayName;

    }

    /**
     * Number of input samples in one prediction.
     */
    public int window() {

        return window;

    }

    /**
     * Default number of fresh samples between predictions.
     */
    public int step() {

        return step;

    }

    /**
     * Canonical model ID used by the inference API and new history entries.
     */
    public @NotNull String identity() {

        return identity;

    }

    /**
     * Resolves canonical and legacy IDs without accepting unknown models.
     *
     * @param identity short ID or legacy family/name pair
     * @return the matching model, or null for missing and unknown IDs
     */
    public static @Nullable ModelId fromIdentity(
            final @Nullable String identity
    ) {

        for (final ModelId model : values()) {
            if (model.identity.equals(identity) || model.legacyIdentity.equals(identity)) {
                return model;
            }
        }
        return null;

    }

}
