package com.algorithmic.music;

import com.algorithmic.music.adapter.GervillPreviewRenderer;
import com.algorithmic.music.adapter.JavaSoundMidiFileWriter;
import com.algorithmic.music.adapter.JavaSoundWavWriter;
import com.algorithmic.music.application.TrackRenderer;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.genre.Genres;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Offline renderer: composes complete, DJ-ready tracks and writes, per track,
 * a multitrack MIDI file for the DAW, a production sheet (.md) and optionally a mixed and mastered
 * preview (.wav) made with the built-in synthesisers. This class parses the command line and wires
 * the Java Sound adapters into {@link TrackRenderer}.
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

        TrackRenderer renderer = new TrackRenderer(
            new JavaSoundMidiFileWriter(), new JavaSoundWavWriter(), new GervillPreviewRenderer());
        for (GenreProfile profile : genres) {
            for (int v = 0; v < variants; v++) {
                renderer.render(profile, seed + v, out.resolve(profile.id()), preview, previewGm);
            }
        }
        System.out.println("\nDone. Open the .md sheet next to each .mid for structure, cue points and mixing notes.");
    }

    private static String value(String[] args, int i, String option) {
        if (i >= args.length) throw new IllegalArgumentException(option + " needs a value");
        return args[i];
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
