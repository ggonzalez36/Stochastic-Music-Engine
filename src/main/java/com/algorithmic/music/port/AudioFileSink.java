package com.algorithmic.music.port;

import java.io.IOException;
import java.nio.file.Path;

/** Outbound port: stores rendered {@link PcmAudio} as a WAV file. */
public interface AudioFileSink {

    /** Writes {@code audio} to {@code file} as WAV, creating missing parent directories. */
    void writeWav(PcmAudio audio, Path file) throws IOException;
}
