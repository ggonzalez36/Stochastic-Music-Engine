package com.algorithmic.music.compose;

import java.util.ArrayList;
import java.util.List;

/**
 * A looping chord progression: one chord per {@code barsPerChord} bars, each chord given by the
 * scale degree of its root (0 = i, 2 = III, 3 = iv, 4 = v, 5 = VI, 6 = VII in a minor key).
 */
public final class Progression {

    private final Key key;
    private final int[] roots;
    private final int barsPerChord;

    public Progression(Key key, int barsPerChord, int... roots) {
        if (roots.length == 0) throw new IllegalArgumentException("Progression needs chords");
        if (barsPerChord < 1) throw new IllegalArgumentException("barsPerChord must be >= 1");
        this.key = key;
        this.roots = roots.clone();
        this.barsPerChord = barsPerChord;
    }

    public Key key() {
        return key;
    }

    /** Root degree of the chord sounding in a bar counted from the start of the loop. */
    public int rootAt(int bar) {
        return roots[Math.floorMod(bar / barsPerChord, roots.length)];
    }

    /** Bars each chord lasts. */
    public int barsPerChord() {
        return barsPerChord;
    }

    /** Loop length in bars. */
    public int lengthBars() {
        return roots.length * barsPerChord;
    }

    /** Scale degrees (root, third, fifth[, seventh, ninth]) of the chord in a bar. */
    public int[] chordDegrees(int bar, int voices) {
        int root = rootAt(bar);
        int[] degrees = new int[voices];
        for (int i = 0; i < voices; i++) degrees[i] = root + 2 * i;
        return degrees;
    }

    /** Whether a scale degree is a tone (root, third or fifth) of the chord in a bar. */
    public boolean isChordTone(int bar, int degree) {
        int rel = Math.floorMod(degree - rootAt(bar), 7);
        return rel == 0 || rel == 2 || rel == 4;
    }

    /** Nearest chord tone (root, third, fifth) to a scale degree, preferring the lower on ties. */
    public int nearestChordTone(int bar, int degree) {
        for (int distance = 0; distance < 4; distance++) {
            if (isChordTone(bar, degree - distance)) return degree - distance;
            if (isChordTone(bar, degree + distance)) return degree + distance;
        }
        return degree;
    }

    /**
     * Voice-led chord: of all inversions of the chord that fit between {@code low} and
     * {@code high}, picks the one that moves least from {@code previous} (smooth pads, no jumps).
     *
     * @param previous Last voicing as MIDI notes, or null for the first chord.
     */
    public List<Integer> voicing(int bar, int voices, int low, int high, List<Integer> previous) {
        int[] degrees = chordDegrees(bar, voices);
        List<List<Integer>> candidates = new ArrayList<>();
        for (int octave = 1; octave <= 6; octave++) {
            for (int inversion = 0; inversion < voices; inversion++) {
                List<Integer> notes = new ArrayList<>(voices);
                for (int i = 0; i < voices; i++) {
                    int d = degrees[(i + inversion) % voices] + (i + inversion >= voices ? 7 : 0);
                    notes.add(key.midi(d, octave));
                }
                if (notes.getFirst() >= low && notes.getLast() <= high) candidates.add(notes);
            }
        }
        if (candidates.isEmpty()) {
            throw new IllegalStateException("No voicing of the chord fits in " + low + ".." + high);
        }
        if (previous == null || previous.isEmpty()) {
            // Start closest to the middle of the range.
            int middle = (low + high) / 2;
            return candidates.stream()
                .min((a, b) -> Integer.compare(Math.abs(centre(a) - middle), Math.abs(centre(b) - middle)))
                .orElseThrow();
        }
        return candidates.stream()
            .min((a, b) -> Integer.compare(distance(a, previous), distance(b, previous)))
            .orElseThrow();
    }

    private static int centre(List<Integer> notes) {
        return (notes.getFirst() + notes.getLast()) / 2;
    }

    private static int distance(List<Integer> a, List<Integer> b) {
        int total = 0;
        int n = Math.min(a.size(), b.size());
        for (int i = 0; i < n; i++) total += Math.abs(a.get(i) - b.get(i));
        return total;
    }
}
