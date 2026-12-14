package com.algorithmic.music.port;

import java.util.List;

/**
 * A Standard MIDI File as plain data, independent of any MIDI library: the resolution and, per
 * track, its events in the order they are written. Composition code builds it; a
 * {@link MidiFileSink} adapter encodes it.
 *
 * @param ppq    Ticks per quarter note.
 * @param tracks Tracks in file order (track 0 is the conductor track of a type-1 file).
 */
public record MidiFile(int ppq, List<Track> tracks) {

    public MidiFile {
        if (ppq <= 0) throw new IllegalArgumentException("ppq must be positive: " + ppq);
        tracks = List.copyOf(tracks);
    }

    /** One track; events are kept in insertion order, which decides the order at equal ticks. */
    public record Track(List<Event> events) {
        public Track {
            events = List.copyOf(events);
        }
    }

    /** A timed event of a track. */
    public sealed interface Event permits Meta, Channel {
        long tick();
    }

    /**
     * Meta event (track name, tempo, marker, end of track...).
     *
     * @param type Meta type byte, for example {@link #TEMPO}.
     * @param data Payload bytes; copied on the way in and out.
     */
    public record Meta(long tick, int type, byte[] data) implements Event {
        public static final int TRACK_NAME = 0x03;
        public static final int MARKER = 0x06;
        public static final int END_OF_TRACK = 0x2F;
        public static final int TEMPO = 0x51;
        public static final int TIME_SIGNATURE = 0x58;
        public static final int KEY_SIGNATURE = 0x59;

        public Meta {
            data = data.clone();
        }

        @Override
        public byte[] data() {
            return data.clone();
        }
    }

    /**
     * Channel voice message.
     *
     * @param command Status nibble, for example {@link #NOTE_ON}.
     * @param channel Zero-based channel [0..15].
     */
    public record Channel(long tick, int command, int channel, int data1, int data2) implements Event {
        public static final int NOTE_OFF = 0x80;
        public static final int NOTE_ON = 0x90;
        public static final int CONTROL_CHANGE = 0xB0;
        public static final int PROGRAM_CHANGE = 0xC0;
    }
}
