package com.algorithmic.music.audio;

import com.algorithmic.music.render.Seeds;

/**
 * Small DSP toolkit for the studio preview: band-limited oscillators, a resonant state-variable
 * filter, seeded noise and helpers. Everything is deterministic so a seed renders the same audio.
 */
final class Dsp {

    static final int SAMPLE_RATE = 44_100;
    static final double TWO_PI = 2 * Math.PI;

    private Dsp() {}

    static double midiToHz(double midi) {
        return 440.0 * Math.pow(2.0, (midi - 69.0) / 12.0);
    }

    static double dbToGain(double db) {
        return Math.pow(10.0, db / 20.0);
    }

    /** Velocity 1..127 to amplitude, slightly curved like a real synth's velocity response. */
    static double velocityGain(int velocity) {
        double v = velocity / 127.0;
        return Math.pow(v, 1.4);
    }

    /** Soft saturation: warm, never clips. */
    static double saturate(double x, double drive) {
        return Math.tanh(x * drive) / Math.tanh(drive);
    }

    /** PolyBLEP residual that removes most aliasing from saw and square edges. */
    static double polyBlep(double t, double dt) {
        if (t < dt) {
            double x = t / dt;
            return x + x - x * x - 1.0;
        } else if (t > 1.0 - dt) {
            double x = (t - 1.0) / dt;
            return x * x + x + x + 1.0;
        }
        return 0.0;
    }

    /** Band-limited sawtooth oscillator with a free-running phase. */
    static final class Saw {
        double phase;

        Saw(double startPhase) {
            this.phase = startPhase;
        }

        double next(double hz) {
            double dt = hz / SAMPLE_RATE;
            double value = 2.0 * phase - 1.0 - polyBlep(phase, dt);
            phase += dt;
            if (phase >= 1.0) phase -= 1.0;
            return value;
        }
    }

    /** Band-limited square oscillator. */
    static final class Square {
        double phase;

        double next(double hz) {
            double dt = hz / SAMPLE_RATE;
            double value = phase < 0.5 ? 1.0 : -1.0;
            value += polyBlep(phase, dt);
            value -= polyBlep((phase + 0.5) % 1.0, dt);
            phase += dt;
            if (phase >= 1.0) phase -= 1.0;
            return value;
        }
    }

    /** Sine oscillator with phase accumulation (for kicks, subs and toms with pitch sweeps). */
    static final class Sine {
        double phase;

        double next(double hz) {
            double value = Math.sin(TWO_PI * phase);
            phase += hz / SAMPLE_RATE;
            if (phase >= 1.0) phase -= 1.0;
            return value;
        }
    }

    /** Seeded white noise (xorshift), uniform in -1..1. */
    static final class Noise {
        private long state;

        Noise(long seed) {
            long mixed = Seeds.mix(seed);
            this.state = mixed == 0 ? 0x9E3779B97F4A7C15L : mixed;
        }

        double next() {
            state ^= state << 13;
            state ^= state >>> 7;
            state ^= state << 17;
            return ((state >>> 11) * 0x1.0p-53) * 2.0 - 1.0;
        }
    }

    /**
     * Topology-preserving-transform state-variable filter (Zavalishin): stable under fast cutoff
     * modulation, which acid lines and filter sweeps need. Gives low-, band- and high-pass outputs.
     */
    static final class Svf {
        private double ic1;
        private double ic2;
        private double lastCutoff = -1;
        private double lastResonance = -1;
        private double k;
        private double a1;
        private double a2;
        private double a3;
        double low;
        double band;
        double high;

        /**
         * @param cutoff    Hz, clamped to a safe range.
         * @param resonance 0 (none) .. 0.98 (screaming).
         */
        double process(double input, double cutoff, double resonance) {
            if (cutoff != lastCutoff || resonance != lastResonance) {
                // Coefficients only change when the cutoff does; callers update it at control rate.
                double fc = Math.clamp(cutoff, 20.0, SAMPLE_RATE * 0.45);
                double g = Math.tan(Math.PI * fc / SAMPLE_RATE);
                k = 2.0 - 2.0 * Math.clamp(resonance, 0.0, 0.98);
                a1 = 1.0 / (1.0 + g * (g + k));
                a2 = g * a1;
                a3 = g * a2;
                lastCutoff = cutoff;
                lastResonance = resonance;
            }
            double v3 = input - ic2;
            double v1 = a1 * ic1 + a2 * v3;
            double v2 = ic2 + a2 * ic1 + a3 * v3;
            ic1 = 2.0 * v1 - ic1;
            ic2 = 2.0 * v2 - ic2;
            low = v2;
            band = v1;
            high = input - k * v1 - v2;
            return low;
        }
    }

    /** One-pole low-pass, for smoothing and gentle tone shaping. */
    static final class OnePole {
        private double z;

        double lowpass(double input, double cutoff) {
            double a = Math.exp(-TWO_PI * cutoff / SAMPLE_RATE);
            z = input * (1 - a) + z * a;
            return z;
        }

        double highpass(double input, double cutoff) {
            return input - lowpass(input, cutoff);
        }
    }

    /** Exponential decay envelope value after {@code t} seconds with time constant {@code tau}. */
    static double decay(double t, double tau) {
        return t < 0 ? 0 : Math.exp(-t / tau);
    }

    /** Attack/release gate: linear attack, sustain while the note is held, exponential release. */
    static double gate(double t, double length, double attack, double release) {
        if (t < 0) return 0;
        double level = t < attack ? t / attack : 1.0;
        if (t > length) level *= Math.exp(-(t - length) / release);
        return level;
    }
}
