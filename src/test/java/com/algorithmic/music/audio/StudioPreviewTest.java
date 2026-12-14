package com.algorithmic.music.audio;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.genre.Genres;
import com.algorithmic.music.render.Song;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders the studio preview of every genre: no clipping, peak at the limiter ceiling, loudness
 * near the target in the loudest section, a quiet breakdown, and byte-identical re-renders.
 *
 * <p>Takes about 1.5 minutes and needs a 3 GB heap, so it only runs with {@code ./mvnw verify -Pslow}.
 */
@Tag("slow")
class StudioPreviewTest {

    static Stream<String> genreIds() {
        return Genres.all().stream().map(g -> g.id());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("genreIds")
    void previewIsLoudCleanAndDeterministic(String genre, @TempDir Path dir) throws Exception {
        Song song = Genres.find(genre).orElseThrow().compose(1);
        File a = dir.resolve("a.wav").toFile();
        File b = dir.resolve("b.wav").toFile();
        StudioRenderer.renderWav(song, a);
        StudioRenderer.renderWav(song, b);
        byte[] bytes = Files.readAllBytes(a.toPath());
        String at = "[" + song.genreName() + "] ";
        assertArrayEquals(bytes, Files.readAllBytes(b.toPath()), at + "same song must render the same WAV");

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
