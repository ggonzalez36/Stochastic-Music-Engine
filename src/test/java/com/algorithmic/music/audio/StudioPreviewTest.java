package com.algorithmic.music.audio;

import com.algorithmic.music.adapter.JavaSoundWavWriter;
import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.genre.Genres;
import com.algorithmic.music.render.Song;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders the studio preview of every genre: no clipping, peak at the limiter ceiling, loudness
 * near the target in the loudest section, a quiet breakdown, and byte-identical re-renders.
 *
 * <p>Takes about 1.5 minutes and needs a 3 GB heap, so it only runs with {@code ./mvnw verify -Pslow}.
 *
 * <p>It also pins the WAV bytes of seed 1, so a refactor cannot change the sound unnoticed. The
 * synth parts are summed per worker thread, and floating-point sums depend on that grouping, so the
 * hashes only hold for the worker count they were recorded with (2, on a 4-CPU machine such as the
 * CI runner). A change meant to alter the sound fails here: listen to it, then replace the hashes
 * with the ones in the failure message.
 */
@Tag("slow")
class StudioPreviewTest {

    /** SHA-256 of the seed-1 preview WAV of each genre, rendered with {@link #RECORDED_WORKERS} workers. */
    private static final Map<String, String> GOLDEN_WAV = Map.of(
        "techno", "aea058458815a4ec2c80f2339a6fc9d72210ced32204e4b932110097b57b4afc",
        "melodic-techno", "c012fa39d63a51c6d3e2b6362cdabd30fdbe26e8bf190c8880dbc3109d032536",
        "acid-techno", "b86319432b3f816b67e3482c0dfc19f6be25db5a44b78f343b97965fb1eed781",
        "trance", "d9fd796cc5e85fb1df9804b460f4b22314098fdeffd6670774c0e843a0111ef9",
        "hard-trance", "0695c4d168e76b998d1815727ec6da6b14828e4cfe24a78d8c1986d292f853dc"
    );
    private static final int RECORDED_WORKERS = 2;

    static Stream<String> genreIds() {
        return Genres.all().stream().map(g -> g.id());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("genreIds")
    void previewIsLoudCleanAndDeterministic(String genre, @TempDir Path dir) throws Exception {
        Song song = Genres.find(genre).orElseThrow().compose(1);
        Path a = dir.resolve("a.wav");
        Path b = dir.resolve("b.wav");
        JavaSoundWavWriter wavWriter = new JavaSoundWavWriter();
        wavWriter.writeWav(StudioRenderer.render(song), a);
        wavWriter.writeWav(StudioRenderer.render(song), b);
        byte[] bytes = Files.readAllBytes(a);
        String at = "[" + song.genreName() + "] ";
        assertArrayEquals(bytes, Files.readAllBytes(b), at + "same song must render the same WAV");
        if (StudioRenderer.WORKERS == RECORDED_WORKERS) {
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            assertEquals(GOLDEN_WAV.get(genre), sha, at + "preview WAV differs from the recorded output");
        }

        int header = 44;
        int frames = (bytes.length - header) / 4;
        double framesPerBar = 44_100 * 4 * 60.0 / song.bpm();
        int peak = 0;
        double loudest = -200;
        double breakdown = 0;
        Arrangement arrangement = song.arrangement();
        for (int s = 0; s < arrangement.sections().size(); s++) {
            int from = (int) (arrangement.startBar(s) * framesPerBar);
            int to = (int) Math.min(frames, (arrangement.startBar(s) + arrangement.sections().get(s).bars()) * framesPerBar);
            double sum = 0;
            for (int f = from; f < to; f++) {
                for (int c = 0; c < 2; c++) {
                    int i = header + f * 4 + c * 2;
                    int v = (short) ((bytes[i + 1] << 8) | (bytes[i] & 0xFF));
                    peak = Math.max(peak, Math.abs(v));
                    sum += (double) v * v;
                }
            }
            double db = 10 * Math.log10(sum / (2.0 * Math.max(1, to - from)) / (32768.0 * 32768.0) + 1e-12);
            loudest = Math.max(loudest, db);
            if (arrangement.sections().get(s).kind() == Section.Kind.BREAKDOWN) breakdown = db;
        }
        double peakDb = 20 * Math.log10(peak / 32768.0);
        assertTrue(peak < 32767, at + "preview clips");
        assertTrue(peakDb <= -0.9 && peakDb >= -3, at + "peak " + peakDb + " dBFS is not at the -1 dBFS ceiling");
        assertTrue(loudest >= -13 && loudest <= -8, at + "loudest section at " + loudest + " dB RMS, expected about -9.5");
        assertTrue(breakdown < loudest - 3, at + "breakdown should be clearly quieter than the drops");
    }
}
