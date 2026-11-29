package com.algorithmic.music.audio;

import com.algorithmic.music.render.PartTrack;

import java.util.List;

/**
 * Converts MIDI ticks to audio frames at a fixed tempo, and reads controller automation.
 */
final class Timeline {

    private final double secondsPerTick;

    Timeline(double bpm, int ppq) {
        this.secondsPerTick = 60.0 / bpm / ppq;
    }

    double seconds(long tick) {
        return tick * secondsPerTick;
    }

    int frameAt(long tick) {
        return (int) Math.round(seconds(tick) * Dsp.SAMPLE_RATE);
    }

    int frames(long ticks) {
        return (int) Math.round(seconds(ticks) * Dsp.SAMPLE_RATE);
    }

    /**
     * Step-wise automation curve of one controller, read in time order. Values are 0..1; before
     * the first point the curve uses {@code initial}.
     */
    static final class Curve {
        private final long[] ticks;
        private final double[] values;
        private final double initial;

        Curve(List<PartTrack.ControlChange> controls, int controller, double initial) {
            List<PartTrack.ControlChange> mine = controls.stream().filter(c -> c.controller() == controller).toList();
            this.ticks = new long[mine.size()];
            this.values = new double[mine.size()];
            for (int i = 0; i < mine.size(); i++) {
                ticks[i] = mine.get(i).tick();
                values[i] = mine.get(i).value() / 127.0;
            }
            this.initial = initial;
        }

        boolean isEmpty() {
            return ticks.length == 0;
        }

        /** Value at a tick, linearly interpolated between automation points. */
        double at(double tick) {
            if (ticks.length == 0 || tick < ticks[0]) return ticks.length == 0 ? initial : values[0];
            int lo = 0;
            int hi = ticks.length - 1;
            while (lo < hi) {
                int mid = (lo + hi + 1) >>> 1;
                if (ticks[mid] <= tick) lo = mid; else hi = mid - 1;
            }
            if (lo == ticks.length - 1) return values[lo];
            double span = ticks[lo + 1] - ticks[lo];
            double f = span <= 0 ? 0 : (tick - ticks[lo]) / span;
            return values[lo] + (values[lo + 1] - values[lo]) * f;
        }
    }

    /** Tick at an audio frame (inverse of {@link #frameAt}). */
    double tickAt(int frame) {
        return frame / (double) Dsp.SAMPLE_RATE / secondsPerTick;
    }
}
