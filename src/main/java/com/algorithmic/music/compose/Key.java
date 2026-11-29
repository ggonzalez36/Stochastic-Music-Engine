package com.algorithmic.music.compose;

import java.util.ArrayList;
import java.util.List;

/**
 * A musical key: tonic pitch class plus scale. All genre tracks are in minor-family keys, so the
 * DJ-facing labels (name, Camelot code, MIDI key signature) are those of the tonic's minor key,
 * which is also what rekordbox, Serato and Mixed In Key report for these tracks.
 *
 * @param tonicPitchClass 0 = C, 1 = C#, ... 11 = B.
 * @param scale           Scale built on the tonic.
 */
public record Key(int tonicPitchClass, Scale scale) {

    private static final String[] NAMES = {"C", "C#", "D", "Eb", "E", "F", "F#", "G", "G#", "A", "Bb", "B"};
    // Camelot wheel number of each minor key ("A" ring), indexed by tonic pitch class.
    private static final int[] CAMELOT_MINOR = {5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10};
    // Sharps (+) or flats (-) in each minor key's signature, indexed by tonic pitch class.
    private static final int[] SIGNATURE_MINOR = {-3, 4, -1, -6, 1, -4, 3, -2, 5, 0, -5, 2};

    public Key {
        if (tonicPitchClass < 0 || tonicPitchClass > 11) {
            throw new IllegalArgumentException("Tonic pitch class must be 0..11, got " + tonicPitchClass);
        }
        if (scale == null) throw new IllegalArgumentException("scale must not be null");
    }

    public static Key of(String tonicName, Scale scale) {
        String n = tonicName.trim();
        for (int i = 0; i < NAMES.length; i++) {
            if (NAMES[i].equalsIgnoreCase(n)) return new Key(i, scale);
        }
        return switch (n.toUpperCase()) {
            case "DB" -> new Key(1, scale);
            case "D#" -> new Key(3, scale);
            case "GB" -> new Key(6, scale);
            case "AB" -> new Key(8, scale);
            case "A#" -> new Key(10, scale);
            default -> throw new IllegalArgumentException("Unknown tonic: " + tonicName);
        };
    }

    /**
     * MIDI note number of a scale degree. Degree 0 is the tonic; degrees beyond 0..6 move by
     * octaves (7 = tonic one octave up, -1 = the seventh below the tonic).
     *
     * @param octave Scientific octave of the tonic (tonic of octave 4 sits between C4 and B4).
     */
    public int midi(int degree, int octave) {
        int value = (octave + 1) * 12 + tonicPitchClass + scale.semitoneOf(degree);
        if (value < 0 || value > 127) {
            throw new IllegalArgumentException("Degree " + degree + " octave " + octave + " is outside MIDI range");
        }
        return value;
    }

    /**
     * Chord built by stacking scale thirds on a degree.
     *
     * @param rootDegree Scale degree of the chord root (0 = i, 5 = VI ...).
     * @param voices     3 = triad, 4 = seventh, 5 = ninth.
     * @param octave     Octave of the tonic used as reference for the root.
     */
    public List<Integer> chord(int rootDegree, int voices, int octave) {
        List<Integer> notes = new ArrayList<>(voices);
        for (int i = 0; i < voices; i++) {
            notes.add(midi(rootDegree + 2 * i, octave));
        }
        return notes;
    }

    /** Whether a MIDI note belongs to this key's scale. */
    public boolean contains(int midiNote) {
        return scale.containsRelative(midiNote - tonicPitchClass);
    }

    public String tonicName() {
        return NAMES[tonicPitchClass];
    }

    /** DJ key label, for example "F minor". */
    public String displayName() {
        return tonicName() + " " + (scale == Scale.NATURAL_MINOR ? "minor" : "minor (" + scale.label() + ")");
    }

    /** Camelot code of the tonic minor key, for example "4A" for F minor. */
    public String camelot() {
        return CAMELOT_MINOR[tonicPitchClass] + "A";
    }

    /** Sharps (positive) or flats (negative) for the MIDI key-signature meta event (minor mode). */
    public int midiKeySignature() {
        return SIGNATURE_MINOR[tonicPitchClass];
    }
}
