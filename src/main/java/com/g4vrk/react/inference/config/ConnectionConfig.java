package com.g4vrk.react.inference.config;

import java.time.Duration;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;
import org.spongepowered.configurate.objectmapping.meta.Setting;

/**
 * {@code connection.yml}: how long calls to the React site may take and whether the server reports its state.
 *
 * @param timeouts     how long a connection and a call may take
 * @param heartbeat    whether the server tells the site once a minute that it is up, with its players, MOTD, icon,
 *                     TPS, MSPT, memory and CPU load
 * @param remoteUpdate whether the site may ask this server to download the latest React and RCP releases
 */
@ConfigSerializable
public record ConnectionConfig(
        TimeoutConfig timeouts,
        boolean heartbeat,
        @Setting("remote-update") boolean remoteUpdate
) {

    @ConfigSerializable
    public record TimeoutConfig(Duration connect, Duration call) {
    }

}
