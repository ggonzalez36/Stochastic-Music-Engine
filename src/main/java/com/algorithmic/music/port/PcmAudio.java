package com.algorithmic.music.port;

/**
 * Rendered audio as interleaved 16-bit signed little-endian PCM, independent of any audio library.
 *
 * @param sampleRate Frames per second, for example 44100.
 * @param channels   Interleaved channels (2 for stereo).
 * @param pcm        Sample bytes, {@code channels * 2} per frame. Not copied: the renderer hands
 *                   over its buffer, which can hold several minutes of audio.
 */
public record PcmAudio(float sampleRate, int channels, byte[] pcm) {

    public static final int BYTES_PER_SAMPLE = 2;

    public PcmAudio {
        if (channels <= 0) throw new IllegalArgumentException("channels must be positive: " + channels);
        if (pcm.length % (channels * BYTES_PER_SAMPLE) != 0) {
            throw new IllegalArgumentException("pcm length " + pcm.length + " is not a whole number of frames");
        }
    }

    public int frames() {
        return pcm.length / (channels * BYTES_PER_SAMPLE);
    }
}
