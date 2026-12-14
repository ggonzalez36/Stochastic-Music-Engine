package com.algorithmic.music.application;

import com.algorithmic.music.genre.Genres;
import com.algorithmic.music.port.AudioFileSink;
import com.algorithmic.music.port.MidiFile;
import com.algorithmic.music.port.MidiFileSink;
import com.algorithmic.music.port.MidiPreviewRenderer;
import com.algorithmic.music.render.Song;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Drives the render use case through in-memory ports: no Java Sound involved. */
class TrackRendererTest {

    private final List<Path> midiPaths = new ArrayList<>();
    private final List<MidiFile> midiFiles = new ArrayList<>();
    private final List<MidiFile> previewed = new ArrayList<>();
    private final List<Path> wavs = new ArrayList<>();

    private final MidiFileSink midiSink = (midi, file) -> {
        midiFiles.add(midi);
        midiPaths.add(file);
    };
    private final AudioFileSink audioSink = (audio, file) -> wavs.add(file);

    @Test
    void writesTheMidiFileAndSheetThroughThePorts(@TempDir Path dir) throws Exception {
        MidiPreviewRenderer gm = (midi, bpm, out) -> previewed.add(midi);
        new TrackRenderer(midiSink, audioSink, gm).render(Genres.find("techno").orElseThrow(), 3, dir, false, true);

        Song song = Genres.find("techno").orElseThrow().compose(3);
        assertEquals(List.of(dir.resolve(song.fileStem() + ".mid")), midiPaths);
        MidiFile midi = midiFiles.getFirst();
        assertEquals(song.ppq(), midi.ppq());
        assertEquals(song.tracks().size() + 1, midi.tracks().size(), "one track per part plus the conductor");
        assertSame(midi, previewed.getFirst(), "the GM preview renders the exported file");
        assertTrue(Files.exists(dir.resolve(song.fileStem() + ".md")), "track sheet written");
        assertTrue(wavs.isEmpty(), "no studio preview unless asked for");
    }

    @Test
    void skipsAnUnavailableGmPreviewWithoutFailing(@TempDir Path dir) throws Exception {
        MidiPreviewRenderer unavailable = (midi, bpm, out) -> {
            throw new IllegalStateException("no offline synth");
        };
        new TrackRenderer(midiSink, audioSink, unavailable).render(Genres.find("trance").orElseThrow(), 1, dir, false, true);
        assertEquals(1, midiFiles.size());
    }
}
