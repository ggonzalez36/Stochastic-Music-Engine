package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Part;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Notes and controller automation of one part, in absolute ticks.
 */
public final class PartTrack {

    /** A note: start and length in ticks, MIDI pitch, velocity 1..127. */
    public record Note(long start, long length, int pitch, int velocity) {
        public Note {
            if (start < 0) throw new IllegalArgumentException("start < 0");
            if (length < 1) throw new IllegalArgumentException("length < 1");
            if (pitch < 0 || pitch > 127) throw new IllegalArgumentException("pitch out of range: " + pitch);
            if (velocity < 1 || velocity > 127) throw new IllegalArgumentException("velocity out of range: " + velocity);
        }

        public long end() {
            return start + length;
        }
    }

    /** A control change (for example CC 74 filter cutoff) at an absolute tick. */
    public record ControlChange(long tick, int controller, int value) {
        public ControlChange {
            if (tick < 0) throw new IllegalArgumentException("tick < 0");
            if (controller < 0 || controller > 127) throw new IllegalArgumentException("controller out of range");
            if (value < 0 || value > 127) throw new IllegalArgumentException("value out of range");
        }
    }

    private final Part part;
    private final List<Note> notes = new ArrayList<>();
    private final List<ControlChange> controls = new ArrayList<>();

    public PartTrack(Part part) {
        this.part = part;
    }

    public Part part() {
        return part;
    }

    public void add(long start, long length, int pitch, int velocity) {
        notes.add(new Note(start, length, pitch, Math.clamp(velocity, 1, 127)));
    }

    public void control(long tick, int controller, int value) {
        controls.add(new ControlChange(tick, controller, Math.clamp(value, 0, 127)));
    }

    /**
     * Notes sorted by start, with same-pitch overlaps resolved: when a note starts before the
     * previous note of the same pitch has ended, the previous one is shortened to end there, and
     * of two notes starting together only the louder survives. This guarantees that no DAW or
     * synth ever receives two NOTE_ONs of one key without a NOTE_OFF in between (stuck notes).
     * Notes of different pitches may still overlap, which is what 303-style slides need.
     */
    public List<Note> notes() {
        List<Note> sorted = new ArrayList<>(notes);
        sorted.sort(Comparator.comparingLong(Note::start).thenComparingInt(Note::pitch)
            .thenComparing(Comparator.comparingInt(Note::velocity).reversed()));
        List<Note> result = new ArrayList<>(sorted.size());
        Note[] lastByPitch = new Note[128];
        int[] indexByPitch = new int[128];
        for (Note n : sorted) {
            Note previous = lastByPitch[n.pitch()];
            if (previous != null && n.start() < previous.end()) {
                if (n.start() == previous.start()) {
                    continue; // duplicate trigger; the louder one was kept
                }
                Note trimmed = new Note(previous.start(), n.start() - previous.start(), previous.pitch(), previous.velocity());
                result.set(indexByPitch[n.pitch()], trimmed);
            }
            lastByPitch[n.pitch()] = n;
            indexByPitch[n.pitch()] = result.size();
            result.add(n);
        }
        return Collections.unmodifiableList(result);
    }

    public List<ControlChange> controls() {
        List<ControlChange> sorted = new ArrayList<>(controls);
        sorted.sort(Comparator.comparingLong(ControlChange::tick));
        return Collections.unmodifiableList(sorted);
    }

    public boolean isEmpty() {
        return notes.isEmpty() && controls.isEmpty();
    }
}
