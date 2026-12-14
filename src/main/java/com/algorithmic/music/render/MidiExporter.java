package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.port.MidiFile;
import com.algorithmic.music.port.MidiFile.Channel;
import com.algorithmic.music.port.MidiFile.Meta;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Lays out a {@link Song} as a Standard MIDI File, type 1 (one track per part). Encoding and
 * writing the file is left to a {@link com.algorithmic.music.port.MidiFileSink} adapter.
 *
 * <p>Track 0 carries the tempo, 4/4 time signature, key signature and one marker per section
 * (Reaper, Logic, Cubase and Studio One import markers; Ableton and FL Studio ignore them, and the
 * track sheet lists the same bar numbers). Every other track holds one part with its name, its
 * General MIDI program (for the preview only) and its notes and CC automation.
 */
public final class MidiExporter {

    private MidiExporter() {}

    public static MidiFile toMidiFile(Song song) {
        long end = song.totalTicks();
        List<MidiFile.Track> tracks = new ArrayList<>();

        List<MidiFile.Event> conductor = new ArrayList<>();
        conductor.add(new Meta(0, Meta.TRACK_NAME, text(song.workingTitle())));
        int microsPerQuarter = (int) Math.round(60_000_000.0 / song.bpm());
        conductor.add(new Meta(0, Meta.TEMPO, new byte[]{
            (byte) (microsPerQuarter >> 16), (byte) (microsPerQuarter >> 8), (byte) microsPerQuarter}));
        conductor.add(new Meta(0, Meta.TIME_SIGNATURE, new byte[]{4, 2, 24, 8}));
        conductor.add(new Meta(0, Meta.KEY_SIGNATURE, new byte[]{(byte) song.key().midiKeySignature(), 1}));
        List<Section> sections = song.arrangement().sections();
        for (int i = 0; i < sections.size(); i++) {
            long tick = song.arrangement().startBar(i) * song.ticksPerBar();
            conductor.add(new Meta(tick, Meta.MARKER, text(sections.get(i).name())));
        }
        conductor.add(new Meta(end, Meta.END_OF_TRACK, new byte[0]));
        tracks.add(new MidiFile.Track(conductor));

        for (Map.Entry<Part, PartTrack> entry : song.tracks().entrySet()) {
            Part part = entry.getKey();
            PartTrack partTrack = entry.getValue();
            int channel = part.channel();

            List<Timed> events = new ArrayList<>();
            events.add(new Timed(0, new Meta(0, Meta.TRACK_NAME, text(part.trackName()))));
            if (!part.isDrum()) {
                events.add(new Timed(1, new Channel(0, Channel.PROGRAM_CHANGE, channel, part.gmProgram(), 0)));
            }
            for (PartTrack.ControlChange cc : partTrack.controls()) {
                events.add(new Timed(2, new Channel(cc.tick(), Channel.CONTROL_CHANGE, channel, cc.controller(), cc.value())));
            }
            long last = 0;
            for (PartTrack.Note note : partTrack.notes()) {
                // At equal ticks NOTE_OFF (order 1) must precede NOTE_ON (order 3), or a repeated
                // note of the same pitch would be cut off the moment it starts.
                events.add(new Timed(1, new Channel(note.end(), Channel.NOTE_OFF, channel, note.pitch(), 64)));
                events.add(new Timed(3, new Channel(note.start(), Channel.NOTE_ON, channel, note.pitch(), note.velocity())));
                last = Math.max(last, note.end());
            }
            events.sort(Comparator.comparingLong((Timed t) -> t.event().tick()).thenComparingInt(Timed::order));
            List<MidiFile.Event> track = new ArrayList<>(events.size() + 1);
            for (Timed e : events) track.add(e.event());
            track.add(new Meta(Math.max(end, last), Meta.END_OF_TRACK, new byte[0]));
            tracks.add(new MidiFile.Track(track));
        }
        return new MidiFile(song.ppq(), tracks);
    }

    private record Timed(int order, MidiFile.Event event) {}

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }
}
