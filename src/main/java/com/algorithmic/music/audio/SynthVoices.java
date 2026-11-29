package com.algorithmic.music.audio;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.render.PartTrack;

import java.util.List;

/**
 * Polyphonic synth voices for the pitched parts: subtractive bass, sub rumble, detuned leads,
 * plucks, pads and supersaw chords, plus a noise riser. Filters are updated at control rate
 * ({@value #CONTROL_RATE} samples) to keep rendering fast.
 */
final class SynthVoices {

    private static final int CONTROL_RATE = 16;

    /** Tone of a genre: how bright or dark each family of sounds is. */
    record Tone(double bassCutoff, double bassDrive, double chordCutoff, double chordDecay, double padCutoff,
                double leadDrive) {}

    static Tone toneFor(String genreId) {
        return switch (genreId) {
            case "trance" -> new Tone(420, 1.6, 6_500, 0.0, 2_600, 1.2);
            case "hard-trance" -> new Tone(520, 3.0, 5_500, 0.0, 2_400, 2.2);
            case "melodic-techno" -> new Tone(300, 1.8, 2_600, 0.35, 1_800, 1.3);
            case "acid-techno" -> new Tone(240, 2.4, 1_900, 0.25, 1_400, 1.6);
            default -> new Tone(220, 2.6, 1_700, 0.22, 1_300, 1.8);   // techno: dark and saturated
        };
    }

    private final long seed;
    private final Tone tone;

    SynthVoices(long seed, Tone tone) {
        this.seed = seed;
        this.tone = tone;
    }

    void render(Part part, List<PartTrack.Note> notes, List<PartTrack.ControlChange> controls,
                Timeline time, Mix.Channel ch) {
        Timeline.Curve cutoff = new Timeline.Curve(controls, 74, 0.75);
        Dsp.Noise noise = new Dsp.Noise(seed * 17 + part.ordinal() + 3);
        int index = 0;
        for (PartTrack.Note n : notes) {
            int start = time.frameAt(n.start());
            int length = Math.max(1, time.frames(n.length()));
            double hz = Dsp.midiToHz(n.pitch());
            double amp = Dsp.velocityGain(n.velocity());
            switch (part) {
                case BASS -> bass(ch, start, length, hz, amp);
                case RUMBLE -> rumble(ch, start, length, hz, amp, noise);
                case LEAD -> lead(ch, start, length, hz, amp, cutoff, time, n.start());
                case ARP -> pluck(ch, start, length, hz, amp, cutoff, time, n.start());
                case PAD -> supersaw(ch, start, length, hz, amp, 5, 0.12, tone.padCutoff(), 0.45, 1.1, 0, index);
                case CHORDS -> supersaw(ch, start, length, hz, amp, 7, 0.18, tone.chordCutoff(), 0.004, 0.14,
                    tone.chordDecay(), index);
                case RISER -> riser(ch, start, length, amp, cutoff, time, n.start(), noise,
                    new Dsp.Noise(seed * 131 + index + 11));
                default -> throw new IllegalArgumentException("No synth voice for " + part);
            }
            index++;
        }
    }

    private void bass(Mix.Channel ch, int start, int length, double hz, double amp) {
        Dsp.Saw saw = new Dsp.Saw(0);
        Dsp.Sine sub = new Dsp.Sine();
        Dsp.Svf filter = new Dsp.Svf();
        int total = length + (int) (0.04 * Dsp.SAMPLE_RATE);
        double fc = tone.bassCutoff();
        for (int i = 0; i < total; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            if (i % CONTROL_RATE == 0) fc = tone.bassCutoff() + 1_600 * Math.exp(-t / 0.06) * amp;
            double osc = saw.next(hz) * 0.7 + sub.next(hz) * 0.6;
            double s = filter.process(osc, fc, 0.25);
            double env = Dsp.gate(t, length / (double) Dsp.SAMPLE_RATE, 0.002, 0.012);
            ch.add(start + i, Dsp.saturate(s, tone.bassDrive()) * env * amp);
        }
    }

    private static void rumble(Mix.Channel ch, int start, int length, double hz, double amp, Dsp.Noise noise) {
        Dsp.Sine a = new Dsp.Sine();
        Dsp.Sine b = new Dsp.Sine();
        Dsp.Svf filter = new Dsp.Svf();
        int total = length + (int) (0.15 * Dsp.SAMPLE_RATE);
        for (int i = 0; i < total; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double osc = a.next(hz) + b.next(hz * 1.008) * 0.7 + noise.next() * 0.25;
            double s = filter.process(Dsp.saturate(osc, 2.8), 110, 0.3);
            double env = Dsp.gate(t, length / (double) Dsp.SAMPLE_RATE, 0.010, 0.05);
            ch.add(start + i, s * env * amp * 1.4);
        }
    }

    private void lead(Mix.Channel ch, int start, int length, double hz, double amp,
                      Timeline.Curve cutoff, Timeline time, long tick) {
        Dsp.Saw left = new Dsp.Saw(0.1);
        Dsp.Saw right = new Dsp.Saw(0.6);
        Dsp.Square sub = new Dsp.Square();
        Dsp.Svf fl = new Dsp.Svf();
        Dsp.Svf fr = new Dsp.Svf();
        double detune = Math.pow(2, 0.09 / 12);
        int total = length + (int) (0.18 * Dsp.SAMPLE_RATE);
        double fc = 1_000;
        for (int i = 0; i < total; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            if (i % CONTROL_RATE == 0) {
                double base = curveToHz(cutoff.at(tick + time.tickAt(i)));
                fc = base * (1 + 1.4 * Math.exp(-t / 0.12));
            }
            double subOsc = sub.next(hz * 0.5) * 0.25;
            double l = fl.process(left.next(hz / detune) + subOsc, fc, 0.35);
            double r = fr.process(right.next(hz * detune) + subOsc, fc, 0.35);
            double env = Dsp.gate(t, length / (double) Dsp.SAMPLE_RATE, 0.004, 0.06) * (0.75 + 0.25 * Math.exp(-t / 0.2));
            ch.add(start + i, Dsp.saturate(l, tone.leadDrive()) * env * amp, Dsp.saturate(r, tone.leadDrive()) * env * amp);
        }
    }

    private static void pluck(Mix.Channel ch, int start, int length, double hz, double amp,
                              Timeline.Curve cutoff, Timeline time, long tick) {
        Dsp.Saw saw = new Dsp.Saw(0.3);
        Dsp.Square square = new Dsp.Square();
        Dsp.Svf filter = new Dsp.Svf();
        int total = length + (int) (0.25 * Dsp.SAMPLE_RATE);
        double fc = 1_000;
        for (int i = 0; i < total; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            if (i % CONTROL_RATE == 0) {
                double base = curveToHz(cutoff.at(tick + time.tickAt(i))) * 0.6;
                fc = base + 3_800 * Math.exp(-t / 0.07);
            }
            double s = filter.process(saw.next(hz) * 0.7 + square.next(hz * 2) * 0.2, fc, 0.3);
            double env = Math.min(1.0, t / 0.002) * Math.exp(-t / 0.2);
            ch.add(start + i, s * env * amp * 1.3);
        }
    }

    /**
     * Detuned saw stack spread across the stereo field.
     *
     * @param decay 0 for sustained chords; otherwise the amplitude decays with this time constant
     *              (stabs).
     */
    private void supersaw(Mix.Channel ch, int start, int length, double hz, double amp, int voices, double spread,
                          double cutoff, double attack, double release, double decay, int index) {
        Dsp.Saw[] saws = new Dsp.Saw[voices];
        double[] ratio = new double[voices];
        double[] pan = new double[voices];
        for (int v = 0; v < voices; v++) {
            double offset = voices == 1 ? 0 : (v / (double) (voices - 1)) * 2 - 1;   // -1..1
            saws[v] = new Dsp.Saw(((seed + index * 7L + v * 13L) % 97) / 97.0);
            ratio[v] = Math.pow(2, offset * spread / 12);
            pan[v] = offset;
        }
        Dsp.Svf fl = new Dsp.Svf();
        Dsp.Svf fr = new Dsp.Svf();
        int total = length + (int) (release * 4 * Dsp.SAMPLE_RATE);
        double norm = 1.0 / Math.sqrt(voices);
        for (int i = 0; i < total; i++) {
            double t = i / (double) Dsp.SAMPLE_RATE;
            double l = 0;
            double r = 0;
            for (int v = 0; v < voices; v++) {
                double s = saws[v].next(hz * ratio[v]);
                l += s * (1 - pan[v]) * 0.5;
                r += s * (1 + pan[v]) * 0.5;
            }
            l = fl.process(l * norm, cutoff, 0.1);
            r = fr.process(r * norm, cutoff, 0.1);
            double env = Dsp.gate(t, length / (double) Dsp.SAMPLE_RATE, attack, release);
            if (decay > 0) env *= 0.35 + 0.65 * Math.exp(-t / decay);
            ch.add(start + i, l * env * amp * 1.5, r * env * amp * 1.5);
        }
    }

    private static void riser(Mix.Channel ch, int start, int length, double amp, Timeline.Curve cutoff,
                              Timeline time, long tick, Dsp.Noise noise, Dsp.Noise other) {
        Dsp.Svf fl = new Dsp.Svf();
        Dsp.Svf fr = new Dsp.Svf();
        double fc = 300;
        double level = 0;
        for (int i = 0; i < length + Dsp.SAMPLE_RATE / 10; i++) {
            if (i % CONTROL_RATE == 0) {
                double c = cutoff.at(tick + time.tickAt(i));
                fc = 250 * Math.pow(40, c);                  // 250 Hz .. 10 kHz
                level = Math.pow(c, 1.6);
            }
            double fade = i < length ? 1.0 : Math.exp(-(i - length) / (0.02 * Dsp.SAMPLE_RATE));
            fl.process(noise.next(), fc, 0.55);
            fr.process(other.next(), fc, 0.55);
            ch.add(start + i, fl.band * level * fade * amp * 1.6, fr.band * level * fade * amp * 1.6);
        }
    }

    /** Maps a 0..1 cutoff curve (CC 74) to Hz exponentially, 150 Hz .. 9 kHz. */
    static double curveToHz(double value) {
        return 150 * Math.pow(60, Math.clamp(value, 0.0, 1.0));
    }
}
