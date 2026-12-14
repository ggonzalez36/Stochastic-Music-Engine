package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Part;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Writes each song to a Standard MIDI File, reads it back with Java Sound, and checks that the
 * file plays exactly what was composed: tempo, markers, and every note at its tick.
 */
class MidiExporterTest {

    private static final String CASES = "com.algorithmic.music.render.Songs#genresAndSeeds";

    @ParameterizedTest(name = "{0} seed {1}")
    @MethodSource(CASES)
    void conductorTrackHasTempoAndOneMarkerPerSection(String genre, long seed) throws Exception {
        Song song = Songs.of(Songs.genre(genre), seed);
        Sequence seq = readBack(song);
        String at = Songs.label(song);

        assertEquals(Sequence.PPQ, seq.getDivisionType(), at + "division type");
        assertEquals(Score.PPQ, seq.getResolution(), at + "resolution");
        assertEquals(song.tracks().size() + 1, seq.getTracks().length, at + "one track per part plus the conductor");
        assertTrue(seq.getTickLength() >= song.totalTicks(), at + "MIDI shorter than the arrangement");

        Track conductor = seq.getTracks()[0];
        Double bpm = null;
        List<Long> markerTicks = new ArrayList<>();
        for (int i = 0; i < conductor.size(); i++) {
            MidiEvent ev = conductor.get(i);
            if (ev.getMessage() instanceof MetaMessage m) {
                if (m.getType() == 0x51) {
                    byte[] d = m.getData();
                    int micros = ((d[0] & 0xFF) << 16) | ((d[1] & 0xFF) << 8) | (d[2] & 0xFF);
                    bpm = 60_000_000.0 / micros;
                }
                if (m.getType() == 0x06) markerTicks.add(ev.getTick());
            }
        }
        assertTrue(bpm != null && Math.abs(bpm - song.bpm()) < 0.01, at + "tempo meta event missing or wrong: " + bpm);
        List<Long> expectedMarkers = new ArrayList<>();
        for (int s = 0; s < song.arrangement().sections().size(); s++) {
            expectedMarkers.add(song.arrangement().startBar(s) * song.ticksPerBar());
        }
        assertEquals(expectedMarkers, markerTicks, at + "section markers must sit on each section's first bar");
    }

    /**
     * Replays every part track message by message: no NOTE_ON on a key that is still sounding, no
     * stray NOTE_OFF, nothing left hanging at the end, and the notes heard are exactly the composed
     * ones, at the same ticks, lengths and velocities.
     */
    @ParameterizedTest(name = "{0} seed {1}")
    @MethodSource(CASES)
    void everyNotePlaysAtItsTickWithoutStuckNotes(String genre, long seed) throws Exception {
        Song song = Songs.of(Songs.genre(genre), seed);
        Sequence seq = readBack(song);
        int t = 1;
        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            String at = Songs.label(song) + e.getKey() + ": ";
            Track track = seq.getTracks()[t++];
            long[] onTick = new long[128];
            int[] onVelocity = new int[128];
            java.util.Arrays.fill(onTick, -1);
            List<PartTrack.Note> played = new ArrayList<>();

            for (int i = 0; i < track.size(); i++) {
                if (!(track.get(i).getMessage() instanceof ShortMessage sm)) continue;
                long tick = track.get(i).getTick();
                int pitch = sm.getData1();
                boolean on = sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() > 0;
                boolean off = sm.getCommand() == ShortMessage.NOTE_OFF
                    || (sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() == 0);
                if (sm.getCommand() == ShortMessage.NOTE_ON || sm.getCommand() == ShortMessage.NOTE_OFF) {
                    assertEquals(e.getKey().channel(), sm.getChannel(), at + "wrong channel");
                }
                if (on) {
                    if (onTick[pitch] >= 0) fail(at + "NOTE_ON on sounding key " + pitch + " at tick " + tick);
                    onTick[pitch] = tick;
                    onVelocity[pitch] = sm.getData2();
                } else if (off) {
                    if (onTick[pitch] < 0) fail(at + "NOTE_OFF without NOTE_ON, key " + pitch + " at tick " + tick);
                    played.add(new PartTrack.Note(onTick[pitch], tick - onTick[pitch], pitch, onVelocity[pitch]));
                    onTick[pitch] = -1;
                }
            }
            for (int p = 0; p < 128; p++) {
                assertEquals(-1, onTick[p], at + "key " + p + " is still sounding at the end");
            }
            Comparator<PartTrack.Note> order = Comparator.comparingLong(PartTrack.Note::start).thenComparingInt(PartTrack.Note::pitch);
            List<PartTrack.Note> expected = new ArrayList<>(e.getValue().notes());
            expected.sort(order);
            played.sort(order);
            assertEquals(expected, played, at + "played notes differ from the composed ones");
        }
    }

    private static Sequence readBack(Song song) throws Exception {
        return MidiSystem.getSequence(new ByteArrayInputStream(Songs.midiBytes(song)));
    }
}
