package com.algorithmic.music.compose;

import com.algorithmic.music.domain.markov.MarkovChainOrder2;
import com.algorithmic.music.domain.model.TransitionState;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Builds melodies the way dance-music hooks are written: a short Markov-generated idea that is
 * repeated and answered, instead of an endless random walk.
 *
 * <p>An 8-bar phrase has the form A A' A A'': the call A (2 bars) is stated, answered by A' (same
 * rhythm, new ending), stated again, and closed by A'' which lands on the chord root. Notes on
 * strong beats snap to chord tones so the hook always fits the harmony; weak-beat notes may pass.
 */
public final class MotifGenerator {

    /** A melody note relative to the phrase start: bar 0..7, step 0..15, length in steps, scale degree. */
    public record MelodyNote(int bar, int step, int length, int degree, boolean accent) {
        public MelodyNote transpose(int degrees) {
            return new MelodyNote(bar, step, length, degree + degrees, accent);
        }
    }

    private final MarkovChainOrder2<Integer> chain;
    private final int lowDegree;
    private final int highDegree;

    /**
     * @param corpus     Training melodies as scale degrees (0 = tonic, 7 = tonic an octave up).
     * @param lowDegree  Lowest degree the melody may use.
     * @param highDegree Highest degree the melody may use.
     */
    public MotifGenerator(List<List<Integer>> corpus, int lowDegree, int highDegree) {
        this.chain = new MarkovChainOrder2<>();
        for (List<Integer> line : corpus) chain.train(line);
        chain.compile();
        this.lowDegree = lowDegree;
        this.highDegree = highDegree;
    }

    /**
     * Generates an 8-bar phrase.
     *
     * @param progression Harmony; bar 0 of the phrase is read as bar {@code harmonyOffset} of it.
     * @param rhythm      Rhythm of the 2-bar call (32 steps) or 1 bar (16 steps, repeated).
     * @param noteLength  Note length in steps; 0 means "until the next note" (legato).
     */
    public List<MelodyNote> phrase(Progression progression, int harmonyOffset, StepPattern rhythm,
                                   int noteLength, RandomGenerator rng) {
        List<MelodyNote> call = segment(progression, harmonyOffset, 0, rhythm, noteLength, rng, null, false);
        List<MelodyNote> answer = segment(progression, harmonyOffset, 2, rhythm, noteLength, rng, call, false);
        List<MelodyNote> restate = shift(call, 4, progression, harmonyOffset);
        List<MelodyNote> close = segment(progression, harmonyOffset, 6, rhythm, noteLength, rng, call, true);

        List<MelodyNote> all = new ArrayList<>();
        all.addAll(call);
        all.addAll(answer);
        all.addAll(restate);
        all.addAll(close);
        return all;
    }

    /**
     * One 2-bar segment starting at phrase bar {@code startBar}. With a {@code template}, keeps
     * the template's first half and regenerates the second half (an "answer").
     */
    private List<MelodyNote> segment(Progression progression, int harmonyOffset, int startBar, StepPattern rhythm,
                                     int noteLength, RandomGenerator rng, List<MelodyNote> template, boolean resolve) {
        List<int[]> slots = new ArrayList<>(); // {bar, step, length, accent}
        for (int b = 0; b < 2; b++) {
            for (StepPattern.Hit hit : rhythm.hitsInBar(b)) {
                slots.add(new int[]{startBar + b, hit.step(), hit.length(), hit.level() == StepPattern.Level.ACCENT ? 1 : 0});
            }
        }
        if (slots.isEmpty()) return List.of();

        List<MelodyNote> notes = new ArrayList<>(slots.size());
        int keep = template == null ? 0 : Math.min(template.size(), slots.size() / 2);
        int prev2 = 0;
        int prev1 = 0;
        for (int i = 0; i < slots.size(); i++) {
            int[] slot = slots.get(i);
            int bar = slot[0];
            int degree = i < keep
                ? template.get(i).degree()
                : fold(chain.next(TransitionState.of(prev2, prev1), rng));
            // Strong beats must sit on a chord tone of the harmony *here*; kept notes from the
            // template were fitted to another bar's chord, so they are re-checked too.
            boolean strong = slot[1] % 4 == 0 || i == 0;
            if (strong && !progression.isChordTone(bar + harmonyOffset, degree)) {
                degree = fold(progression.nearestChordTone(bar + harmonyOffset, degree));
            }
            boolean lastNote = i == slots.size() - 1;
            if (resolve && lastNote) {
                degree = closestTo(degree, progression.rootAt(bar + harmonyOffset));
            }
            // A held step ("x__") sets the length explicitly; otherwise use noteLength or legato.
            int length = slot[2] > 1 ? slot[2] : noteLength > 0 ? noteLength : legatoLength(slots, i);
            notes.add(new MelodyNote(bar, slot[1], length, degree, slot[3] == 1));
            prev2 = prev1;
            prev1 = degree;
        }
        return notes;
    }

    /** Copies a segment to another bar, re-snapping strong-beat notes to the harmony found there. */
    private List<MelodyNote> shift(List<MelodyNote> segment, int startBar, Progression progression, int harmonyOffset) {
        List<MelodyNote> moved = new ArrayList<>(segment.size());
        int base = segment.isEmpty() ? 0 : segment.getFirst().bar();
        for (MelodyNote n : segment) {
            int bar = startBar + (n.bar() - base);
            int degree = n.degree();
            if (n.step() % 4 == 0 && !progression.isChordTone(bar + harmonyOffset, degree)) {
                degree = fold(progression.nearestChordTone(bar + harmonyOffset, degree));
            }
            moved.add(new MelodyNote(bar, n.step(), n.length(), degree, n.accent()));
        }
        return moved;
    }

    private static int legatoLength(List<int[]> slots, int i) {
        int[] slot = slots.get(i);
        long here = slot[0] * 16L + slot[1];
        long next = i + 1 < slots.size() ? slots.get(i + 1)[0] * 16L + slots.get(i + 1)[1] : here + 4;
        return (int) Math.max(1, next - here);
    }

    /** Moves a degree by octaves into [lowDegree, highDegree]. */
    private int fold(int degree) {
        while (degree < lowDegree) degree += 7;
        while (degree > highDegree) degree -= 7;
        return degree;
    }

    /** The degree equal to {@code target} modulo 7 that is closest to {@code from}, within range. */
    private int closestTo(int from, int target) {
        int best = fold(target);
        for (int d = target - 21; d <= target + 21; d += 7) {
            if (d >= lowDegree && d <= highDegree && Math.abs(d - from) < Math.abs(best - from)) best = d;
        }
        return best;
    }
}
