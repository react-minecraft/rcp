package com.g4vrk.react.inference.heartbeat;

import com.g4vrk.react.api.platform.ServerSnapshot;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Builds the JSON body of a heartbeat from a server snapshot.
 */
public final class HeartbeatPayload {

    static final int MAX_MOTD_CHARS = 256;
    static final int MAX_COUNT = 1_000_000;
    static final double MAX_TPS = 1000.0D;
    static final double MAX_MSPT = 100_000.0D;
    static final double MAX_CPU = 100.0D;
    private static final char LEGACY_CODE = '\u00A7';

    private final String platform;
    private final String pluginVersion;
    private final String rcpVersion;

    public HeartbeatPayload(
            final @NotNull String platform,
            final @NotNull String pluginVersion,
            final @NotNull String rcpVersion
    ) {

        this.platform = platform;
        this.pluginVersion = pluginVersion;
        this.rcpVersion = rcpVersion;

    }

    /**
     * Builds the body.
     *
     * @param status        the server snapshot
     * @param uptimeSeconds how long the server has been running
     * @param icon          the server icon, or null when there is none
     * @param sendIcon      whether the icon bytes go along, instead of only their hash
     * @param host          the JVM memory and CPU load
     * @param update        the state of the remote update
     * @return the fields of the JSON object
     */
    public @NotNull Map<String, Object> build(
            final @NotNull ServerSnapshot status,
            final long uptimeSeconds,
            final @Nullable ServerIcon.Image icon,
            final boolean sendIcon,
            final @NotNull HostSnapshot host,
            final @NotNull UpdateReport update
    ) {

        final Map<String, Object> body = new LinkedHashMap<>(24);
        body.put("online", clamp(status.online()));
        body.put("max", clamp(status.max()));
        body.put("motd", plainMotd(status.motd()));
        if (icon != null) {
            body.put("icon_sha", icon.sha());
            if (sendIcon) {
                body.put("icon", icon.base64());
            }
        }
        final Double tps = status.tps();
        if (tps != null && Double.isFinite(tps) && tps >= 0.0D) {
            body.put("tps", Math.round(Math.min(tps, MAX_TPS) * 100.0D) / 100.0D);
        }
        final Double mspt = status.mspt();
        if (mspt != null && Double.isFinite(mspt) && mspt >= 0.0D) {
            body.put("mspt", Math.round(Math.min(mspt, MAX_MSPT) * 100.0D) / 100.0D);
        }
        body.put("ram_used_mb", host.ramUsedMb());
        if (host.ramMaxMb() > 0) {
            body.put("ram_max_mb", host.ramMaxMb());
        }
        final Double cpu = host.cpu();
        if (cpu != null && Double.isFinite(cpu) && cpu >= 0.0D) {
            body.put("cpu", Math.round(Math.min(cpu, MAX_CPU) * 100.0D) / 100.0D);
        }
        body.put("update_state", update.state());
        if (!update.note().isEmpty()) {
            body.put("update_note", update.note());
        }
        body.put("mc", status.minecraftVersion());
        body.put("platform", platform);
        body.put("plugin_version", pluginVersion);
        body.put("rcp_version", rcpVersion);
        body.put("uptime_s", Math.max(0L, uptimeSeconds));
        return body;

    }

    /**
     * Strips legacy {@code §} formatting codes and control characters and cuts the text to 256 characters.
     */
    static @NotNull String plainMotd(final @NotNull String motd) {

        final StringBuilder plain = new StringBuilder(Math.min(motd.length(), MAX_MOTD_CHARS));
        for (int index = 0; index < motd.length(); index++) {
            final char character = motd.charAt(index);
            if (character == LEGACY_CODE) {
                index++;
            } else if (character < ' ' || character == '\u007F') {
                plain.append(' ');
            } else {
                plain.append(character);
            }
        }
        final String text = plain.toString().strip();
        if (text.length() <= MAX_MOTD_CHARS) {
            return text;
        }
        int end = MAX_MOTD_CHARS;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end).stripTrailing();

    }

    private static int clamp(final int value) {

        return Math.max(0, Math.min(MAX_COUNT, value));

    }

}
