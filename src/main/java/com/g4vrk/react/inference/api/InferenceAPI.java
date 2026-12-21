package com.g4vrk.react.inference.api;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Read-only information about the models in the running inference RCP.
 *
 * <p>Implementations are provided by the inference RCP and registered through
 * {@code RCPEnvironment.services()}.</p>
 */
@ApiStatus.NonExtendable
public interface InferenceAPI {

    /**
     * Returns the canonical IDs of all bundled models, independent of account access
     * and the local filter. Resolve legacy IDs with
     * {@link com.g4vrk.react.inference.model.ModelId#fromIdentity(String)}.
     *
     * @return immutable list of model identities
     */
    @NotNull List<String> modelIds();

}
