package com.algorithmic.music.audio;

import com.algorithmic.music.render.PartTrack;

import java.util.List;

/**
 * Monophonic TB-303 style voice. One oscillator and one resonant filter run continuously across
 * the whole line, as on the hardware:
 * <ul>
 *     <li>a note that overlaps the next one <b>slides</b>: the pitch glides and the envelopes are
 *         not retriggered;</li>
 *     <li>an <b>accent</b> (velocity above 110) opens the filter further, shortens its decay and
 *         plays louder;</li>
 *     <li>CC 74 sets the cutoff and CC 71 the resonance; the output is driven into saturation.</li>
 * </ul>
 */
final class AcidVoice {

    private static final int CONTROL_RATE = 8;
    private static final double GLIDE_SECONDS = 0.045;

    void render(List<PartTrack.Note> notes, List<PartTrack.ControlChange> controls, Timeline time, Mix.Channel ch) {
        if (notes.isEmpty()) return;
        Timeline.Curve cutoff = new Timeline.Curve(controls, 74, 0.5);
        Timeline.Curve resonance = new Timeline.Curve(controls, 71, 0.65);
        Dsp.Saw saw = new Dsp.Saw(0);
        Dsp.Svf filter = new Dsp.Svf();
        double currentHz = Dsp.midiToHz(notes.getFirst().pitch());
        double envStart = 0;                 // frame where the envelopes were last triggered
        boolean accent = false;
        double amp = 0;
        double fc = 500;
        double res = 0.8;

        for (int i = 0; i < notes.size(); i++) {
            PartTrack.Note n = notes.get(i);
            int start = time.frameAt(n.start());
            int end = time.frameAt(n.end());
            PartTrack.Note next = i + 1 < notes.size() ? notes.get(i + 1) : null;
            int nextStart = next == null ? Integer.MAX_VALUE : time.frameAt(next.start());
            boolean slidesIntoNext = next != null && n.end() > next.start();
            boolean slidFromPrevious = i > 0 && notes.get(i - 1).end() > n.start();

            if (!slidFromPrevious) {
                envStart = start;
                accent = n.velocity() > 110;
                amp = Dsp.velocityGain(n.velocity()) * (accent ? 1.25 : 1.0);
            }
            double targetHz = Dsp.midiToHz(n.pitch());
            double glideCoeff = Math.exp(-1.0 / (GLIDE_SECONDS * Dsp.SAMPLE_RATE));
            if (!slidFromPrevious) currentHz = targetHz;

            int release = (int) (0.015 * Dsp.SAMPLE_RATE);
            int stop = slidesIntoNext ? nextStart : Math.min(nextStart, end + release);
            for (int f = start; f < stop; f++) {
                double t = (f - envStart) / Dsp.SAMPLE_RATE;
                currentHz = targetHz + (currentHz - targetHz) * glideCoeff;
                if ((f - start) % CONTROL_RATE == 0) {
                    double tick = time.tickAt(f);
                    double base = 120 * Math.pow(40, Math.clamp(cutoff.at(tick), 0.0, 1.0));   // 120 Hz .. 4.8 kHz
                    double envAmount = accent ? 4_200 : 2_000;
                    double envDecay = accent ? 0.09 : 0.20;
                    fc = base + envAmount * Math.exp(-t / envDecay) * (0.4 + 0.6 * (1 - cutoff.at(tick) * 0.5));
                    res = 0.6 + 0.37 * Math.clamp(resonance.at(tick), 0.0, 1.0);
                }
                double gate = f < end ? Math.min(1.0, (f - start) / (0.003 * Dsp.SAMPLE_RATE) + (slidFromPrevious ? 1 : 0))
                                      : Math.exp(-(f - end) / (0.006 * Dsp.SAMPLE_RATE));
                double ampEnv = gate * (0.65 + 0.35 * Math.exp(-t / 0.6));
                double s = filter.process(saw.next(currentHz), fc, res);
                ch.add(f, Dsp.saturate(s * 1.4, 2.2) * ampEnv * amp);
            }
        }
    }
}
