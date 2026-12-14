package com.g4vrk.react.inference.heartbeat;

import com.g4vrk.react.api.platform.ServerSnapshot;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the MOTD cleanup and the fields a heartbeat carries.
 */
final class HeartbeatPayloadTest {

    private static final HeartbeatPayload PAYLOAD = new HeartbeatPayload("paper", "2.0.1", "1.0.1");
    private static final HostSnapshot HOST = new HostSnapshot(512, 2048, 37.456D);
    private static final UpdateReport IDLE = new UpdateReport(UpdateReport.STATE_IDLE, "");
    private static final ServerIcon.Image ICON = new ServerIcon.Image("a".repeat(64), "QUJD");

    @Test
    void stripsLegacyCodesAndControlCharacters() {

        assertEquals("Hello World  !", HeartbeatPayload.plainMotd("§aHello §l§nWorld\n\u0000!"));
        assertEquals("", HeartbeatPayload.plainMotd("§"));
        assertEquals("a", HeartbeatPayload.plainMotd("  a §"));

    }

    @Test
    void cutsTheMotdToTheLimitWithoutSplittingASurrogatePair() {

        assertEquals(HeartbeatPayload.MAX_MOTD_CHARS, HeartbeatPayload.plainMotd("x".repeat(1000)).length());
        final String pair = "x".repeat(HeartbeatPayload.MAX_MOTD_CHARS - 1) + "😀";
        final String cut = HeartbeatPayload.plainMotd(pair);
        assertEquals(HeartbeatPayload.MAX_MOTD_CHARS - 1, cut.length());
        assertFalse(Character.isHighSurrogate(cut.charAt(cut.length() - 1)));

    }

    @Test
    void sendsTheIconBytesOnlyWhenAsked() {

        final ServerSnapshot status = new ServerSnapshot(5, 100, "§6Hi", "1.21.4", 19.987D, 51.234D);

        final Map<String, Object> withIcon = PAYLOAD.build(status, 90L, ICON, true, HOST, IDLE);
        assertEquals(5, withIcon.get("online"));
        assertEquals(100, withIcon.get("max"));
        assertEquals("Hi", withIcon.get("motd"));
        assertEquals("1.21.4", withIcon.get("mc"));
        assertEquals("paper", withIcon.get("platform"));
        assertEquals("2.0.1", withIcon.get("plugin_version"));
        assertEquals("1.0.1", withIcon.get("rcp_version"));
        assertEquals(19.99D, withIcon.get("tps"));
        assertEquals(90L, withIcon.get("uptime_s"));
        assertEquals(ICON.sha(), withIcon.get("icon_sha"));
        assertEquals("QUJD", withIcon.get("icon"));

        final Map<String, Object> hashOnly = PAYLOAD.build(status, 90L, ICON, false, HOST, IDLE);
        assertEquals(ICON.sha(), hashOnly.get("icon_sha"));
        assertFalse(hashOnly.containsKey("icon"));

        final Map<String, Object> noIcon = PAYLOAD.build(status, 90L, null, false, HOST, IDLE);
        assertFalse(noIcon.containsKey("icon_sha"));
        assertFalse(noIcon.containsKey("icon"));

    }

    @Test
    void leavesOutUnknownTpsAndBoundsTheNumbers() {

        final Map<String, Object> noTps = PAYLOAD.build(new ServerSnapshot(1, 2, "", "1.16.5", null, null), 0L, null, false, HOST, IDLE);
        assertFalse(noTps.containsKey("tps"));

        final Map<String, Object> bad = PAYLOAD.build(
                new ServerSnapshot(-3, Integer.MAX_VALUE, "", "1.16.5", Double.NaN, -1D), -5L, null, false, HOST, IDLE);
        assertFalse(bad.containsKey("tps"));
        assertEquals(0, bad.get("online"));
        assertEquals(HeartbeatPayload.MAX_COUNT, bad.get("max"));
        assertEquals(0L, bad.get("uptime_s"));

        assertTrue(PAYLOAD.build(new ServerSnapshot(1, 2, "", "1.16.5", 5000D, 1e9D), 0L, null, false, HOST, IDLE)
                .get("tps").equals(HeartbeatPayload.MAX_TPS));

    }

    @Test
    void carriesMsptMemoryCpuAndUpdateState() {

        final ServerSnapshot status = new ServerSnapshot(1, 2, "", "1.21.4", 20D, 51.234D);
        final UpdateReport staged = new UpdateReport(UpdateReport.STATE_STAGED, "plugin 2.0.1, RCP 1.0.2");

        final Map<String, Object> body = PAYLOAD.build(status, 0L, null, false, HOST, staged);
        assertEquals(51.23D, body.get("mspt"));
        assertEquals(512, body.get("ram_used_mb"));
        assertEquals(2048, body.get("ram_max_mb"));
        assertEquals(37.46D, body.get("cpu"));
        assertEquals("staged", body.get("update_state"));
        assertEquals("plugin 2.0.1, RCP 1.0.2", body.get("update_note"));

        final Map<String, Object> bare = PAYLOAD.build(
                new ServerSnapshot(1, 2, "", "1.21.4", null, Double.NaN),
                0L,
                null,
                false,
                new HostSnapshot(1, 0, null),
                IDLE
        );
        assertFalse(bare.containsKey("mspt"));
        assertFalse(bare.containsKey("ram_max_mb"));
        assertFalse(bare.containsKey("cpu"));
        assertFalse(bare.containsKey("update_note"));
        assertEquals("idle", bare.get("update_state"));

        assertEquals(
                100.0D,
                PAYLOAD.build(status, 0L, null, false, new HostSnapshot(1, 1, 250D), IDLE).get("cpu")
        );

    }

    @Test
    void cleansTheUpdateNote() {

        final UpdateReport report = new UpdateReport(UpdateReport.STATE_FAILED, "a\nb\u0000" + "x".repeat(500));
        assertEquals(UpdateReport.MAX_NOTE_CHARS, report.note().length());
        assertFalse(report.note().contains("\n"));

    }

}
