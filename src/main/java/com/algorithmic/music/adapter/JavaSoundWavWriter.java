package com.algorithmic.music.adapter;

import com.algorithmic.music.port.AudioFileSink;
import com.algorithmic.music.port.PcmAudio;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** {@link AudioFileSink} on Java Sound: writes PCM WAV files with {@code javax.sound.sampled}. */
public final class JavaSoundWavWriter implements AudioFileSink {

    @Override
    public void writeWav(PcmAudio audio, Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null && !Files.isDirectory(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new IOException("Cannot create " + parent, e);
            }
        }
        AudioFormat format = new AudioFormat(audio.sampleRate(), PcmAudio.BYTES_PER_SAMPLE * 8, audio.channels(), true, false);
        try (AudioInputStream stream = new AudioInputStream(new ByteArrayInputStream(audio.pcm()), format, audio.frames())) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, file.toFile());
        }
    }
}
