package com.g4vrk.react.inference.heartbeat;

import org.jetbrains.annotations.NotNull;

/**
 * The state of the remote update, as the site shows it.
 *
 * @param state one of the {@code STATE_} constants
 * @param note  a short plain text of at most {@value #MAX_NOTE_CHARS} characters, empty when there is nothing to add
 */
public record UpdateReport(
        @NotNull String state,
        @NotNull String note
) {

    public static final String STATE_IDLE = "idle";
    public static final String STATE_DOWNLOADING = "downloading";
    public static final String STATE_STAGED = "staged";
    public static final String STATE_FAILED = "failed";
    public static final String STATE_DISABLED = "disabled";
    public static final int MAX_NOTE_CHARS = 160;

    public UpdateReport {

        note = clean(note);

    }

    /**
     * Keeps one line of printable characters and cuts it to the limit.
     */
    private static @NotNull String clean(final @NotNull String note) {

        final StringBuilder plain = new StringBuilder(Math.min(note.length(), MAX_NOTE_CHARS));
        for (int index = 0; index < note.length() && plain.length() < MAX_NOTE_CHARS; index++) {
            final char character = note.charAt(index);
            plain.append(character < ' ' || character == '\u007F' ? ' ' : character);
        }
        if (plain.length() > 0 && Character.isHighSurrogate(plain.charAt(plain.length() - 1))) {
            plain.setLength(plain.length() - 1);
        }
        return plain.toString().strip();

    }

}
