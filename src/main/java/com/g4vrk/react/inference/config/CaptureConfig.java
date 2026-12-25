package com.g4vrk.react.inference.config;

import org.spongepowered.configurate.objectmapping.ConfigSerializable;

/**
 * {@code capture.yml}: whether the events of fights are sent to the React site.
 *
 * @param enabled whether fights are captured and sent at all
 * @param mobs    whether mobs are tracked as targets besides players and end crystals
 * @param blocks  whether the blocks around crystal and anchor fights are captured
 */
@ConfigSerializable
public record CaptureConfig(
        boolean enabled,
        boolean mobs,
        boolean blocks
) {

    public static final CaptureConfig DISABLED = new CaptureConfig(false, false, true);

}
