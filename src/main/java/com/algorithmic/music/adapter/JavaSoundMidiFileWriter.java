package com.algorithmic.music.adapter;

import com.algorithmic.music.port.MidiFile;
import com.algorithmic.music.port.MidiFileSink;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** {@link MidiFileSink} on Java Sound: encodes a {@link MidiFile} with {@code javax.sound.midi}. */
public final class JavaSoundMidiFileWriter implements MidiFileSink {

    private static final int TYPE_1 = 1;

    @Override
    public void write(MidiFile midi, Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null && !Files.isDirectory(parent)) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new IOException("Cannot create directory " + parent, e);
            }
        }
        MidiSystem.write(toSequence(midi), TYPE_1, file.toFile());
    }

    /** Writes {@code midi} as a type-1 Standard MIDI File to {@code out}. */
    public void write(MidiFile midi, OutputStream out) throws IOException {
        MidiSystem.write(toSequence(midi), TYPE_1, out);
    }

    /** Builds the Java Sound sequence, adding each track's events in their listed order. */
    public static Sequence toSequence(MidiFile midi) {
        try {
            Sequence sequence = new Sequence(Sequence.PPQ, midi.ppq());
            for (MidiFile.Track source : midi.tracks()) {
                Track track = sequence.createTrack();
                for (MidiFile.Event event : source.events()) {
                    track.add(new MidiEvent(message(event), event.tick()));
                }
            }
            return sequence;
        } catch (InvalidMidiDataException e) {
            throw new IllegalArgumentException("Invalid MIDI data: " + e.getMessage(), e);
        }
    }

    private static MidiMessage message(MidiFile.Event event) throws InvalidMidiDataException {
        return switch (event) {
            case MidiFile.Meta m -> {
                byte[] data = m.data();
                yield new MetaMessage(m.type(), data, data.length);
            }
            case MidiFile.Channel c -> new ShortMessage(c.command(), c.channel(), c.data1(), c.data2());
        };
    }
}
