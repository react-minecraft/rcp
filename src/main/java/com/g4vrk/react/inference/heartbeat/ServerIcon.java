package com.g4vrk.react.inference.heartbeat;

import com.g4vrk.react.inference.link.HexCodec;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The {@code server-icon.png} of the server, read again only when the file changes.
 */
public final class ServerIcon {

    static final int MAX_BYTES = 64 * 1024;

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    private final Path file;

    private long modified;
    private long size = -1L;
    private @Nullable Image image;

    public ServerIcon(final @NotNull Path file) {

        this.file = file;

    }

    /**
     * Returns the current icon, or null when the file is missing, larger than 64 KB or not a PNG.
     *
     * <p>Meant for one background thread: it touches the disk, but only reads the file after a change.</p>
     */
    public synchronized @Nullable Image read() {

        try {
            final BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            if (!attributes.isRegularFile() || attributes.size() > MAX_BYTES) {
                return forget();
            }
            final long time = attributes.lastModifiedTime().toMillis();
            if (image != null && time == modified && attributes.size() == size) {
                return image;
            }
            final byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > MAX_BYTES || bytes.length < PNG_SIGNATURE.length
                    || !Arrays.equals(bytes, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length)) {
                return forget();
            }
            modified = time;
            size = attributes.size();
            image = new Image(sha256(bytes), Base64.getEncoder().encodeToString(bytes));
            return image;
        } catch (final IOException ignored) {
            return forget();
        }

    }

    private @Nullable Image forget() {

        image = null;
        size = -1L;
        return null;

    }

    private static @NotNull String sha256(final byte @NotNull [] bytes) {

        try {
            return HexCodec.encode(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }

    }

    /**
     * A PNG ready to send.
     *
     * @param sha    lowercase hex SHA-256 of the file
     * @param base64 the file in base64
     */
    public record Image(
            @NotNull String sha,
            @NotNull String base64
    ) {

    }

}
