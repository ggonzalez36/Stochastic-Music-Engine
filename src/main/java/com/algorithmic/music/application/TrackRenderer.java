package com.algorithmic.music.application;

import com.algorithmic.music.audio.StudioRenderer;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.port.AudioFileSink;
import com.algorithmic.music.port.MidiFile;
import com.algorithmic.music.port.MidiFileSink;
import com.algorithmic.music.port.MidiPreviewRenderer;
import com.algorithmic.music.render.MidiExporter;
import com.algorithmic.music.render.Song;
import com.algorithmic.music.render.TrackSheetWriter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Offline render use case: composes one track and writes its multitrack MIDI file, production
 * sheet and optional previews. All MIDI and audio output goes through ports; the entry point
 * chooses the adapters.
 */
public final class TrackRenderer {

    private final MidiFileSink midiSink;
    private final AudioFileSink audioSink;
    private final MidiPreviewRenderer gmPreview;

    public TrackRenderer(MidiFileSink midiSink, AudioFileSink audioSink, MidiPreviewRenderer gmPreview) {
        this.midiSink = midiSink;
        this.audioSink = audioSink;
        this.gmPreview = gmPreview;
    }

    /**
     * Renders {@code profile} with {@code seed} into {@code dir}.
     *
     * @param preview   also render the studio preview WAV with the built-in synths
     * @param previewGm also render the General MIDI preview; skipped with a message if unavailable
     */
    public void render(GenreProfile profile, long seed, Path dir, boolean preview, boolean previewGm) throws IOException {
        Song song = profile.compose(seed);
        String stem = song.fileStem();
        Path midiPath = dir.resolve(stem + ".mid");
        MidiFile midi = MidiExporter.toMidiFile(song);
        midiSink.write(midi, midiPath);
        TrackSheetWriter.write(song, dir.resolve(stem + ".md"), midiPath.getFileName().toString());

        int notes = song.tracks().values().stream().mapToInt(t -> t.notes().size()).sum();
        System.out.printf(Locale.ROOT, "%-15s seed %-4d %5.1f BPM  %-3s  %3d bars  %s  %2d tracks  %5d notes  -> %s%n",
            profile.displayName(), seed, song.bpm(), song.key().camelot(), song.arrangement().totalBars(),
            mmss(song.durationSeconds()), song.tracks().size(), notes, midiPath);

        if (preview) {
            Path wav = dir.resolve(stem + "_preview.wav");
            long t0 = System.nanoTime();
            audioSink.writeWav(StudioRenderer.render(song), wav);
            System.out.printf(Locale.ROOT, "                preview -> %s (%.1f s)%n", wav, (System.nanoTime() - t0) / 1e9);
        }
        if (previewGm) {
            Path wav = dir.resolve(stem + "_preview_gm.wav");
            try {
                gmPreview.renderWav(midi, song.bpm(), wav);
                System.out.println("                GM preview -> " + wav);
            } catch (IllegalStateException e) {
                System.err.println("                GM preview skipped: " + e.getMessage());
            }
        }
    }

    private static String mmss(double seconds) {
        long s = Math.round(seconds);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
