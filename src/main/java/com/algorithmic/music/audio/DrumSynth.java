package com.algorithmic.music.audio;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.render.PartTrack;

import java.util.List;

/**
 * Synthesised drum machine in the spirit of the 909: every sound is built from oscillators and
 * noise, so the preview needs no sample library. Drum notes are one-shots; their MIDI length is
 * ignored.
 */
final class DrumSynth {

    /** Kick character of a genre. */
    record KickVoice(double startHz, double endHz, double pitchTau, double ampTau, double drive, double click) {}

    // 808-style metallic oscillator frequencies for hats, ride and crash.
    private static final double[] METAL = {205.3, 304.4, 369.6, 522.7, 540.0, 800.0};

    private final long seed;

    DrumSynth(long seed) {
        this.seed = seed;
    }

    /** Kick tuned to the track's key: tonic in octave 1, or its fifth when the tonic is too low. */
    static KickVoice kickFor(String genreId, int tonicPitchClass) {
        double tonic = Dsp.midiToHz(24 + tonicPitchClass);          // octave 1
        double end = tonic < 40 ? tonic * 1.5 : tonic;
        return switch (genreId) {
            // Short bodies (decay ~0.15 s after a 30 ms hold): punch, not a sustained boom.
            case "melodic-techno" -> new KickVoice(150, end, 0.040, 0.12, 1.6, 0.22);
            case "trance" -> new KickVoice(175, end, 0.030, 0.10, 2.0, 0.42);
            case "hard-trance" -> new KickVoice(230, end, 0.028, 0.16, 5.0, 0.45);
            case "acid-techno" -> new KickVoice(200, end, 0.032, 0.10, 2.6, 0.36);
            default -> new KickVoice(190, end, 0.034, 0.10, 2.4, 0.36);   // techno
        };
    }

    /** Noise variants per drum sound, played round-robin so repeated hits are not identical. */
    private static final int VARIANTS = 4;

    /**
     * Synthesises each drum sound once per variant, as a drum machine's voice would sound, then
     * places scaled copies on every hit. Much faster than synthesising each hit.
     */
    void render(Part part, List<PartTrack.Note> notes, Timeline time, Mix.Channel ch, KickVoice kick) {
        float[][] shots = new float[VARIANTS][];
        for (int v = 0; v < VARIANTS; v++) {
            Dsp.Noise noise = new Dsp.Noise(seed * 31 + part.ordinal() * 7L + v + 1);
            Shot shot = new Shot();
            switch (part) {
                case KICK -> kick(shot, 0, 1, kick, noise);
                case CLAP -> clap(shot, 0, 1, noise);
                case SNARE -> snare(shot, 0, 1, noise);
                case CLOSED_HAT -> hat(shot, 0, 1, noise, 0.045, 7_500);
                case OPEN_HAT -> hat(shot, 0, 1, noise, 0.26, 6_500);
                case RIDE -> ride(shot, 0, 1, noise);
                case PERC -> perc(shot, 0, 1, noise);
                case SHAKER -> shaker(shot, 0, 1, noise);
                case TOM -> tom(shot, 0, 1);
                case CRASH -> crash(shot, 0, 1, noise);
                default -> throw new IllegalArgumentException("Not a drum: " + part);
            }
            shots[v] = shot.samples();
        }
        int hit = 0;
        for (PartTrack.Note n : notes) {
            int start = time.frameAt(n.start());
            double amp = Dsp.velocityGain(n.velocity());
            float[] shot = shots[hit++ % VARIANTS];
            for (int i = 0; i < shot.length; i++) ch.add(start + i, shot[i] * amp);
        }
    }

    /** Collects one synthesised hit (mono). */
    private static final class Shot implements Sink {
        private float[] data = new float[Dsp.SAMPLE_RATE];
        private int length;

        @Override
        public void add(int frame, double sample) {
            if (frame >= data.length) data = java.util.Arrays.copyOf(data, Math.max(frame + 1, data.length * 2));
            data[frame] += (float) sample;
            length = Math.max(length, frame + 1);
        }

        float[] samples() {
            return java.util.Arrays.copyOf(data, length);
        }
    }

    /** Where the drum generators write; a mono sample at a frame. */
    interface Sink {
        void add(int frame, double sample);
    }

    private static void kick(Sink ch, int start, double amp, KickVoice v, Dsp.Noise noise) {
        double hold = 0.03;
        int length = (int) ((hold + v.ampTau() * 5) * Dsp.SAMPLE_RATE);
        Dsp.Sine body = new Dsp.Sine();
        Dsp.Svf clickFilter = new Dsp.Svf();
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double hz = v.endHz() + (v.startHz() - v.endHz()) * Math.exp(-t / v.pitchTau());
            double env = (t < 0.002 ? t / 0.002 : 1.0) * (t < hold ? 1.0 : Math.exp(-(t - hold) / v.ampTau()));
            // Saturate the oscillator, then apply the envelope: the drive adds weight and harmonics
            // without flattening the decay (saturating after the envelope would stretch the tail).
            double s = Dsp.saturate(body.next(hz) * 1.2, v.drive()) * env;
            clickFilter.process(noise.next(), 3_500, 0.2);
            double click = clickFilter.band * Math.exp(-t / 0.004) * v.click() * 3;
            ch.add(start + i, (s + click) * amp);
        }
    }

    private static void clap(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Svf filter = new Dsp.Svf();
        int length = (int) (0.35 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            // Three quick hand claps, then the room tail.
            double env = 0;
            for (int k = 0; k < 3; k++) env = Math.max(env, Dsp.decay(t - k * 0.011, 0.005));
            env = Math.max(env, 0.55 * Dsp.decay(t - 0.022, 0.09));
            filter.process(noise.next(), 1_250, 0.45);
            ch.add(start + i, filter.band * env * amp * 2.2);
        }
    }

    private static void snare(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Svf filter = new Dsp.Svf();
        Dsp.Sine tone = new Dsp.Sine();
        int length = (int) (0.3 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            filter.process(noise.next(), 2_400, 0.3);
            double body = tone.next(185 + 40 * Math.exp(-t / 0.01)) * Dsp.decay(t, 0.06);
            double rattle = filter.band * Dsp.decay(t, 0.11) * 1.6;
            ch.add(start + i, Dsp.saturate(body * 0.7 + rattle, 1.5) * amp);
        }
    }

    private static void hat(Sink ch, int start, double amp, Dsp.Noise noise, double tau, double cutoff) {
        Dsp.Square[] osc = metal();
        Dsp.Svf filter = new Dsp.Svf();
        int length = (int) (tau * 5 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double metal = 0;
            for (int k = 0; k < osc.length; k++) metal += osc[k].next(METAL[k] * 2.0);
            double raw = metal / osc.length * 0.6 + noise.next() * 0.5;
            filter.process(raw, cutoff, 0.15);
            double env = (t < 0.0008 ? t / 0.0008 : 1.0) * Dsp.decay(t, tau);
            ch.add(start + i, filter.high * env * amp * 1.3);
        }
    }

    private static void ride(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Square[] osc = metal();
        Dsp.Svf filter = new Dsp.Svf();
        int length = (int) (1.2 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double metal = 0;
            for (int k = 0; k < osc.length; k++) metal += osc[k].next(METAL[k] * 3.1);
            filter.process(metal / osc.length + noise.next() * 0.15, 5_200, 0.35);
            double env = Dsp.decay(t, 0.05) * 0.5 + Dsp.decay(t, 0.45) * 0.5;
            ch.add(start + i, filter.band * env * amp * 1.6);
        }
    }

    private static void perc(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Sine a = new Dsp.Sine();
        Dsp.Sine b = new Dsp.Sine();
        int length = (int) (0.12 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double s = a.next(1_720) * 0.6 + b.next(860) * 0.4;
            double click = noise.next() * Dsp.decay(t, 0.0015) * 0.5;
            ch.add(start + i, (s * Dsp.decay(t, 0.028) + click) * amp);
        }
    }

    private static void shaker(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Svf filter = new Dsp.Svf();
        int length = (int) (0.12 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            filter.process(noise.next(), 6_500, 0.3);
            double env = (t < 0.01 ? t / 0.01 : 1.0) * Dsp.decay(t - 0.01, 0.035);
            ch.add(start + i, filter.band * env * amp * 1.4);
        }
    }

    private static void tom(Sink ch, int start, double amp) {
        Dsp.Sine body = new Dsp.Sine();
        int length = (int) (0.45 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double hz = 105 + 60 * Math.exp(-t / 0.04);
            ch.add(start + i, Dsp.saturate(body.next(hz) * Dsp.decay(t, 0.16), 1.6) * amp);
        }
    }

    private static void crash(Sink ch, int start, double amp, Dsp.Noise noise) {
        Dsp.Square[] osc = metal();
        Dsp.Svf filter = new Dsp.Svf();
        int length = (int) (3.0 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double metal = 0;
            for (int k = 0; k < osc.length; k++) metal += osc[k].next(METAL[k] * 4.3);
            filter.process(metal / osc.length * 0.5 + noise.next() * 0.7, 4_500, 0.1);
            double env = (t < 0.003 ? t / 0.003 : 1.0) * Dsp.decay(t, 0.7);
            ch.add(start + i, filter.high * env * amp * 1.2);
        }
    }

    private static Dsp.Square[] metal() {
        Dsp.Square[] osc = new Dsp.Square[METAL.length];
        for (int k = 0; k < osc.length; k++) osc[k] = new Dsp.Square();
        return osc;
    }
}
