package com.g4vrk.react.inference.heartbeat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Verifies that only a small PNG is sent and that the file is read again only after it changes.
 */
final class ServerIconTest {

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    @Test
    void readsAPngAndKeepsItUntilTheFileChanges(@TempDir final Path directory) throws IOException {

        final Path file = directory.resolve("server-icon.png");
        final ServerIcon icon = new ServerIcon(file);
        assertNull(icon.read());

        Files.write(file, png(10));
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_000L));
        final ServerIcon.Image first = icon.read();
        assertNotNull(first);
        assertEquals(64, first.sha().length());
        assertEquals(png(10).length, Base64.getDecoder().decode(first.base64()).length);
        assertSame(first, icon.read());

        Files.write(file, png(20));
        Files.setLastModifiedTime(file, FileTime.fromMillis(2_000L));
        assertNotEquals(first.sha(), icon.read().sha());

        Files.delete(file);
        assertNull(icon.read());

    }

    @Test
    void ignoresFilesThatAreNotSmallPngs(@TempDir final Path directory) throws IOException {

        final Path file = directory.resolve("server-icon.png");
        final ServerIcon icon = new ServerIcon(file);

        Files.write(file, new byte[] {'G', 'I', 'F', '8', '9', 'a', 0, 0, 0});
        assertNull(icon.read());

        Files.write(file, png(ServerIcon.MAX_BYTES));
        assertNull(icon.read());

        Files.write(file, png(ServerIcon.MAX_BYTES - SIGNATURE.length));
        assertNotNull(icon.read());

    }

    private static byte[] png(final int extra) {

        final byte[] bytes = new byte[SIGNATURE.length + extra];
        System.arraycopy(SIGNATURE, 0, bytes, 0, SIGNATURE.length);
        return bytes;

    }

}
