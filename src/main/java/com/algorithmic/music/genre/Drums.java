package com.algorithmic.music.genre;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.compose.StepPattern;
import com.algorithmic.music.render.Score;

import java.util.SplittableRandom;

/**
 * Shared drum programming: grooves from step patterns, phrase fills, kick drops, crashes,
 * snare-roll build-ups and risers. Genres combine these with their own patterns and tempos.
 */
final class Drums {

    private Drums() {}

    /** Scales a base velocity by the energy of the section containing {@code bar}. */
    static int energy(Score s, int bar, int base) {
        double e = s.section(bar).energy();
        return (int) Math.round(base * (0.80 + 0.20 * e));
    }

    /**
     * Plays a step pattern on a drum part for one bar.
     *
     * @param humanizeVelocity Maximum random velocity change (+/-).
     * @param humanizeTicks    Maximum random timing shift in ticks (+/-); keep 0 for kick and clap.
     */
    static void play(Score s, Part part, int bar, StepPattern pattern, int baseVelocity,
                     SplittableRandom rng, int humanizeVelocity, int humanizeTicks) {
        int base = energy(s, bar, baseVelocity);
        for (StepPattern.Hit hit : pattern.hitsInBar(s.barInSection(bar))) {
            int velocity = hit.level().velocity(base) + jitter(rng, humanizeVelocity);
            long tick = Score.tick(bar, hit.step()) + jitter(rng, humanizeTicks);
            s.noteTicks(part, Math.max(0, tick), Score.STEP / 2, part.drumNote(), Math.clamp(velocity, 1, 127));
        }
    }

    /**
     * Four-on-the-floor kick. On the last bar before a drop the kick stops after beat 3: the
     * missing beat is the classic "pull-back" that makes the drop hit harder.
     */
    static void fourOnTheFloor(Score s, int bar, int velocity) {
        Section next = s.nextSection(bar);
        boolean pullBack = s.barsToSectionEnd(bar) == 0 && next != null && next.kind() == Section.Kind.DROP;
        int beats = pullBack ? 3 : 4;
        for (int beat = 0; beat < beats; beat++) {
            s.hit(Part.KICK, bar, beat * 4, velocity);
        }
    }

    /** True on the last bar of every 8-bar phrase. */
    static boolean phraseEnd(Score s, int bar) {
        return s.barInSection(bar) % 8 == 7;
    }

    /**
     * Fill on beat 4 of the last bar of a phrase. Three shapes, chosen by the random stream so the
     * same track keeps the same fills on every render.
     */
    static void fill(Score s, int bar, SplittableRandom rng, int baseVelocity) {
        int base = energy(s, bar, baseVelocity);
        switch (rng.nextInt(3)) {
            case 0 -> { // snare 16ths, crescendo
                for (int i = 0; i < 4; i++) s.hit(Part.SNARE, bar, 12 + i, base - 24 + i * 10);
            }
            case 1 -> { // tom run
                s.hit(Part.TOM, bar, 12, base - 10);
                s.hit(Part.SNARE, bar, 13, base - 20);
                s.hit(Part.TOM, bar, 14, base - 4);
                s.hit(Part.TOM, bar, 15, base);
            }
            default -> { // snare 32nds on the second half of beat 4
                s.hit(Part.SNARE, bar, 12, base - 20);
                s.hit(Part.SNARE, bar, 13, base - 16);
                for (int i = 0; i < 4; i++) s.hit(Part.SNARE, bar, 14 + i * 0.5, base - 12 + i * 6);
            }
        }
    }

    static void crash(Score s, int bar, int velocity) {
        s.hit(Part.CRASH, bar, 0, velocity);
    }

    /**
     * Snare roll across the build-up bars at the end of the section containing {@code bar}:
     * quarters, then 8ths, then 16ths, and 32nds on the final beat, with a steady crescendo.
     * Call once per bar; it does nothing outside the build zone.
     */
    static void snareRoll(Score s, int bar, int fromVelocity, int toVelocity) {
        int buildBars = s.section(bar).buildBars();
        if (buildBars == 0 || !s.inBuild(bar)) return;
        int index = buildBars - 1 - s.barsToSectionEnd(bar);       // 0 .. buildBars-1
        double progress = (index + 1) / (double) buildBars;
        double step = progress <= 0.25 ? 4 : progress <= 0.5 ? 2 : 1;
        boolean last = index == buildBars - 1;
        for (double pos = 0; pos < 16; pos += step) {
            double p = (index + pos / 16.0) / buildBars;
            int velocity = (int) Math.round(fromVelocity + (toVelocity - fromVelocity) * p);
            if (last && pos >= 12) {
                s.hit(Part.SNARE, bar, pos, velocity);
                s.hit(Part.SNARE, bar, pos + 0.5, velocity);
            } else {
                s.hit(Part.SNARE, bar, pos, velocity);
            }
        }
    }

    /**
     * White-noise riser over the build-up: one long note on the riser track plus a CC 74 cutoff
     * ramp from closed to open. Call on the first bar of the build.
     */
    static void riser(Score s, int firstBuildBar, int bars) {
        long start = Score.tick(firstBuildBar, 0);
        long length = (long) bars * Score.BAR - Score.STEP;
        // Pitched on the tonic so a tonal riser patch stays in key; noise risers ignore the pitch.
        s.noteTicks(Part.RISER, start, length, s.key().midi(0, 4), 100);
        int points = bars * 8;
        for (int i = 0; i <= points; i++) {
            s.control(Part.RISER, start + (long) i * length / points, 74, (int) Math.round(127.0 * i / points));
        }
    }

    static int jitter(SplittableRandom rng, int amount) {
        return amount <= 0 ? 0 : rng.nextInt(-amount, amount + 1);
    }
}
