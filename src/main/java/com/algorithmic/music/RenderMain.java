package com.algorithmic.music;

import com.algorithmic.music.adapter.JavaSoundMidiFileWriter;
import com.algorithmic.music.adapter.JavaSoundWavWriter;
import com.algorithmic.music.audio.StudioRenderer;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.genre.Genres;
import com.algorithmic.music.render.MidiExporter;
import com.algorithmic.music.render.PreviewRenderer;
import com.algorithmic.music.render.Song;
import com.algorithmic.music.render.TrackSheetWriter;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Offline renderer: composes complete, DJ-ready tracks and writes, per track,
 * a multitrack MIDI file for the DAW, a production sheet (.md) and optionally a mixed and mastered
 * preview (.wav) made with the built-in synthesisers.
 *
 * <pre>
 *   render [genre|all] [--seed N] [--variants K] [--out DIR] [--preview] [--preview-gm]
 *
 *   render all                      one track per genre, seed 1
 *   render trance --variants 5      five trance versions (seeds 1..5) to choose from
 *   render acid-techno --seed 42 --preview
 * </pre>
 */
public final class RenderMain {

    public static void main(String[] args) throws Exception {
        String genre = "all";
        long seed = 1;
        int variants = 1;
        Path out = Path.of("output");
        boolean preview = false;
        boolean previewGm = false;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--seed" -> seed = Long.parseLong(value(args, ++i, a));
                case "--variants" -> variants = Integer.parseInt(value(args, ++i, a));
                case "--out" -> out = Path.of(value(args, ++i, a));
                case "--preview" -> preview = true;
                case "--preview-gm" -> previewGm = true;
                case "--help", "-h" -> {
                    usage();
                    return;
                }
                default -> {
                    if (a.startsWith("--")) {
                        System.err.println("Unknown option: " + a);
                        usage();
                        System.exit(2);
                    }
                    genre = a;
                }
            }
        }
        if (variants < 1) throw new IllegalArgumentException("--variants must be >= 1");

        List<GenreProfile> genres = new ArrayList<>();
        if (genre.equalsIgnoreCase("all")) {
            genres.addAll(Genres.all());
        } else {
            String wanted = genre;
            genres.add(Genres.find(wanted).orElseThrow(() -> new IllegalArgumentException(
                "Unknown genre '" + wanted + "'. Available: all, "
                    + String.join(", ", Genres.all().stream().map(GenreProfile::id).toList()))));
        }

        for (GenreProfile profile : genres) {
            for (int v = 0; v < variants; v++) {
                render(profile, seed + v, out.resolve(profile.id()), preview, previewGm);
            }
        }
        System.out.println("\nDone. Open the .md sheet next to each .mid for structure, cue points and mixing notes.");
    }

    private static void render(GenreProfile profile, long seed, Path dir, boolean preview, boolean previewGm)
        throws Exception {
        Song song = profile.compose(seed);
        String stem = song.fileStem();
        File midi = dir.resolve(stem + ".mid").toFile();
        new JavaSoundMidiFileWriter().write(MidiExporter.toMidiFile(song), midi.toPath());
        TrackSheetWriter.write(song, dir.resolve(stem + ".md"), midi.getName());

        int notes = song.tracks().values().stream().mapToInt(t -> t.notes().size()).sum();
        System.out.printf(Locale.ROOT, "%-15s seed %-4d %5.1f BPM  %-3s  %3d bars  %s  %2d tracks  %5d notes  -> %s%n",
            profile.displayName(), seed, song.bpm(), song.key().camelot(), song.arrangement().totalBars(),
            mmss(song.durationSeconds()), song.tracks().size(), notes, midi.getPath());

        if (preview) {
            File wav = dir.resolve(stem + "_preview.wav").toFile();
            long t0 = System.nanoTime();
            new JavaSoundWavWriter().writeWav(StudioRenderer.render(song), wav.toPath());
            System.out.printf(Locale.ROOT, "                preview -> %s (%.1f s)%n", wav.getPath(), (System.nanoTime() - t0) / 1e9);
        }
        if (previewGm) {
            File wav = dir.resolve(stem + "_preview_gm.wav").toFile();
            try {
                PreviewRenderer.renderWav(JavaSoundMidiFileWriter.toSequence(MidiExporter.toMidiFile(song)), song.bpm(), wav);
                System.out.println("                GM preview -> " + wav.getPath());
            } catch (IllegalStateException e) {
                System.err.println("                GM preview skipped: " + e.getMessage());
            }
        }
    }

    private static String value(String[] args, int i, String option) {
        if (i >= args.length) throw new IllegalArgumentException(option + " needs a value");
        return args[i];
    }

    private static String mmss(double seconds) {
        long s = Math.round(seconds);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static void usage() {
        System.out.println("""
            Usage: render [genre|all] [--seed N] [--variants K] [--out DIR] [--preview] [--preview-gm]
              genres: all, techno, melodic-techno, acid-techno, trance, hard-trance
              --seed N      first random seed (default 1); the same seed gives the same track
              --variants K  render K versions with seeds N..N+K-1 to choose the best
              --out DIR     output folder (default: output)
              --preview     also render a mixed and mastered preview .wav with the built-in synths
                            (909-style drums, 303, supersaws, sidechain, reverb, limiter); ~15 s per track
              --preview-gm  also render a plain General MIDI preview with the JDK synth (needs the JVM flag
                            --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED; render.bat adds it)
            """);
    }
}
