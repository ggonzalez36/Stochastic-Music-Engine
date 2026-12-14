package com.algorithmic.music.port;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Outbound port: renders a {@link MidiFile} to a quick General MIDI preview WAV with a software
 * synthesizer, for checking structure and groove.
 */
public interface MidiPreviewRenderer {

    /**
     * Renders {@code midi} at {@code bpm} to {@code out}.
     *
     * @throws IllegalStateException if this runtime cannot render offline; the caller may skip
     *                               the preview
     */
    void renderWav(MidiFile midi, double bpm, Path out) throws IOException;
}
