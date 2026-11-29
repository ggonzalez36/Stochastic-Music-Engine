package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Writes a {@link Song} as a Standard MIDI File, type 1 (one track per part).
 *
 * <p>Track 0 carries the tempo, 4/4 time signature, key signature and one marker per section
 * (Reaper, Logic, Cubase and Studio One import markers; Ableton and FL Studio ignore them, and the
 * track sheet lists the same bar numbers). Every other track holds one part with its name, its
 * General MIDI program (for the preview only) and its notes and CC automation.
 */
public final class MidiExporter {

    private static final int META_TRACK_NAME = 0x03;
    private static final int META_MARKER = 0x06;
    private static final int META_END_OF_TRACK = 0x2F;
    private static final int META_TEMPO = 0x51;
    private static final int META_TIME_SIGNATURE = 0x58;
    private static final int META_KEY_SIGNATURE = 0x59;

    private MidiExporter() {}

    public static Sequence toSequence(Song song) throws InvalidMidiDataException {
        Sequence sequence = new Sequence(Sequence.PPQ, song.ppq());
        long end = song.totalTicks();

        Track conductor = sequence.createTrack();
        conductor.add(meta(META_TRACK_NAME, text(song.workingTitle()), 0));
        int microsPerQuarter = (int) Math.round(60_000_000.0 / song.bpm());
        conductor.add(meta(META_TEMPO, new byte[]{
            (byte) (microsPerQuarter >> 16), (byte) (microsPerQuarter >> 8), (byte) microsPerQuarter}, 0));
        conductor.add(meta(META_TIME_SIGNATURE, new byte[]{4, 2, 24, 8}, 0));
        conductor.add(meta(META_KEY_SIGNATURE, new byte[]{(byte) song.key().midiKeySignature(), 1}, 0));
        List<Section> sections = song.arrangement().sections();
        for (int i = 0; i < sections.size(); i++) {
            long tick = song.arrangement().startBar(i) * song.ticksPerBar();
            conductor.add(meta(META_MARKER, text(sections.get(i).name()), tick));
        }
        conductor.add(meta(META_END_OF_TRACK, new byte[0], end));

        for (Map.Entry<Part, PartTrack> entry : song.tracks().entrySet()) {
            Part part = entry.getKey();
            PartTrack partTrack = entry.getValue();
            Track track = sequence.createTrack();
            int channel = part.channel();

            List<Timed> events = new ArrayList<>();
            events.add(new Timed(0, 0, meta(META_TRACK_NAME, text(part.trackName()), 0).getMessage()));
            if (!part.isDrum()) {
                events.add(new Timed(0, 1, shortMessage(ShortMessage.PROGRAM_CHANGE, channel, part.gmProgram(), 0)));
            }
            for (PartTrack.ControlChange cc : partTrack.controls()) {
                events.add(new Timed(cc.tick(), 2, shortMessage(ShortMessage.CONTROL_CHANGE, channel, cc.controller(), cc.value())));
            }
            long last = 0;
            for (PartTrack.Note note : partTrack.notes()) {
                // At equal ticks NOTE_OFF (order 1) must precede NOTE_ON (order 3), or a repeated
                // note of the same pitch would be cut off the moment it starts.
                events.add(new Timed(note.end(), 1, shortMessage(ShortMessage.NOTE_OFF, channel, note.pitch(), 64)));
                events.add(new Timed(note.start(), 3, shortMessage(ShortMessage.NOTE_ON, channel, note.pitch(), note.velocity())));
                last = Math.max(last, note.end());
            }
            events.sort(Comparator.comparingLong(Timed::tick).thenComparingInt(Timed::order));
            for (Timed e : events) {
                track.add(new MidiEvent(e.message(), e.tick()));
            }
            track.add(meta(META_END_OF_TRACK, new byte[0], Math.max(end, last)));
        }
        return sequence;
    }

    public static void write(Song song, File file) throws IOException, InvalidMidiDataException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create directory " + parent);
        }
        MidiSystem.write(toSequence(song), 1, file);
    }

    private record Timed(long tick, int order, MidiMessage message) {}

    private static MidiEvent meta(int type, byte[] data, long tick) throws InvalidMidiDataException {
        return new MidiEvent(new MetaMessage(type, data, data.length), tick);
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static ShortMessage shortMessage(int command, int channel, int data1, int data2) throws InvalidMidiDataException {
        return new ShortMessage(command, channel, data1, data2);
    }
}
