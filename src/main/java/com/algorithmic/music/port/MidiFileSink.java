package com.algorithmic.music.port;

import java.io.IOException;
import java.nio.file.Path;

/** Outbound port: stores a {@link MidiFile} as a type-1 Standard MIDI File. */
public interface MidiFileSink {

    /** Writes {@code midi} to {@code file}, creating missing parent directories. */
    void write(MidiFile midi, Path file) throws IOException;
}
