package com.g4vrk.react.inference.link;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Keeps the server's {@link Credential} in {@code .link}, encrypted with AES-GCM under a key derived from the fingerprint.
 * <p>
 * The file holds base64 of a 12 byte IV followed by the ciphertext, so a copy on another machine does not open.
 * The plaintext is the access token, then the PKCS#8 private key and the X.509 public key in base64, one per line.
 * A file with the token alone comes from before the keys and opens as an unsigned credential.
 */
public final class LinkStore {

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final long MAX_FILE_BYTES = 16L * 1024L;
    private static final String KEY_ALGORITHM = "Ed25519";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path file;
    private final SecretKeySpec key;

    public LinkStore(final @NotNull Path file, final @NotNull String fingerprint) {

        this.file = file;
        this.key = new SecretKeySpec(ServerFingerprint.sha256(fingerprint + "link"), "AES");

    }

    /**
     * @return the stored credential, or null when there is none or it was saved on another machine
     */
    public @Nullable Credential load() throws IOException {

        if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE_BYTES) {
            return null;
        }
        final byte[] data;
        try {
            data = Base64.getDecoder().decode(Files.readString(file, StandardCharsets.US_ASCII).trim());
        } catch (final IllegalArgumentException exception) {
            return null;
        }
        if (data.length <= IV_LENGTH) {
            return null;
        }
        try {
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, IV_LENGTH));
            return read(new String(cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH), StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException | IllegalArgumentException exception) {
            return null;
        }

    }

    public void save(final @NotNull Credential credential) throws IOException {

        final String token = credential.accessToken();
        if (token.isEmpty() || token.length() > MAX_FILE_BYTES || token.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new IOException("Invalid access token");
        }
        final byte[] iv = new byte[IV_LENGTH];
        RANDOM.nextBytes(iv);
        final byte[] encrypted;
        try {
            final Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            encrypted = cipher.doFinal(write(credential).getBytes(StandardCharsets.UTF_8));
        } catch (final GeneralSecurityException exception) {
            throw new IOException("Could not encrypt the link", exception);
        }
        final byte[] data = Arrays.copyOf(iv, IV_LENGTH + encrypted.length);
        System.arraycopy(encrypted, 0, data, IV_LENGTH, encrypted.length);
        final String encoded = Base64.getEncoder().encodeToString(data);
        if (encoded.length() > MAX_FILE_BYTES) {
            throw new IOException("The encoded link exceeds the file size limit");
        }

        final Path parent = file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        final Path temporary = Files.createTempFile(parent, file.getFileName() + ".", ".tmp");
        try {
            Files.writeString(temporary, encoded, StandardCharsets.US_ASCII);
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (final AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }

    }

    private static String write(final Credential credential) {

        final KeyPair keys = credential.keys();
        if (keys == null) {
            return credential.accessToken();
        }
        final Base64.Encoder encoder = Base64.getEncoder();
        return credential.accessToken()
                + "\n" + encoder.encodeToString(keys.getPrivate().getEncoded())
                + "\n" + encoder.encodeToString(keys.getPublic().getEncoded());

    }

    private static @Nullable Credential read(final String plaintext) throws GeneralSecurityException {

        final String[] lines = plaintext.split("\n", -1);
        if (lines.length == 1) {
            return lines[0].isBlank() ? null : Credential.unsigned(lines[0]);
        }
        if (lines.length != 3 || lines[0].isBlank()) {
            return null;
        }
        final Base64.Decoder decoder = Base64.getDecoder();
        final KeyFactory factory = KeyFactory.getInstance(KEY_ALGORITHM);
        final KeyPair keys = new KeyPair(
                factory.generatePublic(new X509EncodedKeySpec(decoder.decode(lines[2]))),
                factory.generatePrivate(new PKCS8EncodedKeySpec(decoder.decode(lines[1])))
        );
        return new Credential(lines[0], keys);

    }

}
