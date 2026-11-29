package com.algorithmic.music.live;

import com.algorithmic.music.compose.StepPattern;

import java.util.List;

/**
 * One line of a live script, compiled: what a track plays on its step pattern.
 *
 * @param name        Track name as written in the script (used by mute/solo).
 * @param line        Script line, for messages.
 * @param kind        What each hit plays.
 * @param pattern     Rhythm, one symbol per 16th.
 * @param channel     Zero-based MIDI channel.
 * @param drumNote    MIDI note for DRUM tracks.
 * @param degrees     Scale degrees cycled hit by hit (NOTES).
 * @param chordRoots  Chord roots as scale degrees, one per {@code barsPerChord} bars (CHORDS, ARP).
 * @param chordVoices 3 for triads, 4 for sevenths.
 * @param barsPerChord Bars each chord lasts.
 * @param octave      Octave of the tonic for pitched tracks.
 * @param velocity    Base velocity; x = this, X = accent, o = ghost.
 * @param lengthSteps Note length in 16ths (0 = default for the kind).
 * @param probability Chance 0..1 that each hit plays.
 * @param controls    Controller automation sent on this track's channel.
 */
public record LiveTrack(
    String name,
    int line,
    Kind kind,
    StepPattern pattern,
    int channel,
    int drumNote,
    List<Integer> degrees,
    List<Integer> chordRoots,
    int chordVoices,
    int barsPerChord,
    int octave,
    int velocity,
    double lengthSteps,
    double probability,
    List<Control> controls
) {
    public enum Kind { DRUM, NOTES, ROOTS, CHORDS, ARP }

    /**
     * Controller automation: a fixed value, or a sine LFO between {@code min} and {@code max}
     * with a period of {@code periodBars} bars.
     */
    public record Control(int controller, int min, int max, double periodBars) {
        public boolean isLfo() {
            return periodBars > 0;
        }

        public int valueAt(double barPosition) {
            if (!isLfo()) return min;
            double phase = Math.sin(2 * Math.PI * barPosition / periodBars);
            return (int) Math.round(min + (max - min) * (phase + 1) / 2);
        }
    }

    public LiveTrack {
        degrees = List.copyOf(degrees);
        chordRoots = List.copyOf(chordRoots);
        controls = List.copyOf(controls);
    }
}
