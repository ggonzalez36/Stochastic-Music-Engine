package com.algorithmic.music.compose;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Drum-machine style step notation, one character per 16th note. The genre composers and the
 * live-coding shell share it.
 *
 * <pre>
 *   x  hit            X  accented hit      o  ghost (soft) hit
 *   .  or -  rest     _  hold the previous hit one more step
 *   spaces and | are ignored, so "x... x... x... x..." reads as four beats
 * </pre>
 *
 * A pattern may have any length; it loops, so a 16-step pattern is one bar and a 32-step pattern
 * spans two.
 */
public final class StepPattern {

    /** One hit: step index from the pattern start, length in steps, and dynamic level. */
    public record Hit(int step, int length, Level level) {}

    public enum Level {
        GHOST(0.55), NORMAL(1.0), ACCENT(1.25);

        private final double factor;

        Level(double factor) {
            this.factor = factor;
        }

        /** Velocity for this level around a base velocity, clamped to 1..127. */
        public int velocity(int base) {
            return Math.clamp(Math.round(base * factor), 1, 127);
        }
    }

    private final String source;
    private final int steps;
    private final List<Hit> hits;

    private StepPattern(String source, int steps, List<Hit> hits) {
        this.source = source;
        this.steps = steps;
        this.hits = hits;
    }

    public static StepPattern parse(String text) {
        List<Hit> hits = new ArrayList<>();
        int step = 0;
        int lastHit = -1;
        for (char c : text.toCharArray()) {
            switch (c) {
                case ' ', '|', '\t' -> { continue; }
                case 'x' -> { hits.add(new Hit(step, 1, Level.NORMAL)); lastHit = hits.size() - 1; }
                case 'X' -> { hits.add(new Hit(step, 1, Level.ACCENT)); lastHit = hits.size() - 1; }
                case 'o' -> { hits.add(new Hit(step, 1, Level.GHOST)); lastHit = hits.size() - 1; }
                case '.', '-' -> lastHit = -1;
                case '_' -> {
                    if (lastHit >= 0) {
                        Hit h = hits.get(lastHit);
                        hits.set(lastHit, new Hit(h.step(), h.length() + 1, h.level()));
                    }
                }
                default -> throw new IllegalArgumentException(
                    "Invalid step symbol '" + c + "' in pattern \"" + text + "\" (use x X o . - _)");
            }
            step++;
        }
        if (step == 0) throw new IllegalArgumentException("Empty pattern");
        return new StepPattern(text, step, Collections.unmodifiableList(hits));
    }

    public int steps() {
        return steps;
    }

    public List<Hit> hits() {
        return hits;
    }

    /** Hits whose step falls in bar {@code barIndex} (0-based) of the looping pattern, re-based to 0..15. */
    public List<Hit> hitsInBar(int barIndex) {
        int barsInPattern = Math.max(1, (steps + 15) / 16);
        int offset = Math.floorMod(barIndex, barsInPattern) * 16;
        List<Hit> result = new ArrayList<>();
        if (steps < 16) {
            // Short patterns repeat inside the bar, e.g. "x." becomes eight 8th notes.
            for (int start = 0; start < 16; start += steps) {
                for (Hit h : hits) {
                    if (start + h.step() < 16) result.add(new Hit(start + h.step(), h.length(), h.level()));
                }
            }
            return result;
        }
        for (Hit h : hits) {
            if (h.step() >= offset && h.step() < offset + 16) {
                result.add(new Hit(h.step() - offset, h.length(), h.level()));
            }
        }
        return result;
    }

    @Override
    public String toString() {
        return source;
    }
}
