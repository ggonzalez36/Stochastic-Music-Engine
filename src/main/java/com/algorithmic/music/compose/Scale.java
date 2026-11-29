package com.algorithmic.music.compose;

/**
 * Seven-note scales used by the genre composers, as semitone offsets from the tonic.
 */
public enum Scale {
    NATURAL_MINOR("minor", new int[]{0, 2, 3, 5, 7, 8, 10}),
    HARMONIC_MINOR("harmonic minor", new int[]{0, 2, 3, 5, 7, 8, 11}),
    PHRYGIAN("phrygian", new int[]{0, 1, 3, 5, 7, 8, 10}),
    DORIAN("dorian", new int[]{0, 2, 3, 5, 7, 9, 10});

    private final String label;
    private final int[] semitones;

    Scale(String label, int[] semitones) {
        this.label = label;
        this.semitones = semitones;
    }

    public String label() {
        return label;
    }

    /** Semitone offset of a scale degree; degree 0 is the tonic and any integer wraps by octaves. */
    public int semitoneOf(int degree) {
        int octave = Math.floorDiv(degree, 7);
        int index = Math.floorMod(degree, 7);
        return octave * 12 + semitones[index];
    }

    /** Whether a pitch class (0..11, relative to the tonic) belongs to the scale. */
    public boolean containsRelative(int relativePitchClass) {
        int pc = Math.floorMod(relativePitchClass, 12);
        for (int s : semitones) {
            if (s == pc) return true;
        }
        return false;
    }
}
