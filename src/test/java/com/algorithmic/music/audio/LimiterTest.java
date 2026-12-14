package com.algorithmic.music.audio;

import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The master limiter: peaks stay under the ceiling, the gain moves in a ramp instead of a step,
 * and material under the ceiling passes through unchanged.
 */
class LimiterTest {

    private static final double CEILING = Dsp.dbToGain(-1.0);
    private static final double LOOKAHEAD = 0.004;
    private static final double RELEASE = 0.08;
    private static final int WINDOW = (int) (LOOKAHEAD * Dsp.SAMPLE_RATE);
    /** The gain is an average over WINDOW samples of values in [0, 1], so it can move at most 1 / WINDOW per sample. */
    private static final double MAX_STEP = 1.0 / WINDOW + 1e-12;

    @Test
    void loudBurstIsRampedNotStepped() {
        int n = Dsp.SAMPLE_RATE / 2;
        int onset = n / 4;
        float[][] lr = stereo(n, i -> (i >= onset && i < onset + n / 4 ? 2.0 : 0.5) * Math.sin(i * 0.06));
        double[] gain = Effects.limiterGain(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);

        assertTrue(maxStep(gain) <= MAX_STEP, "largest gain step " + maxStep(gain) + " exceeds " + MAX_STEP);
        // The ramp starts no earlier than one window before the burst and is spread over the window.
        assertEquals(1.0, gain[onset - WINDOW - 1], 0.0, "gain moved before the look-ahead window");
        assertTrue(gain[onset - WINDOW / 2] < 1.0 && gain[onset - WINDOW / 2] > CEILING / 2.0,
            "gain halfway into the ramp is " + gain[onset - WINDOW / 2]);
        assertEquals(CEILING / 2.0, gain[onset + WINDOW], 0.01, "gain one window into the burst");
        Effects.limit(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertPeakSafe(lr);
    }

    @Test
    void randomKicksNeverPassTheCeilingAndNeverStep() {
        SplittableRandom random = new SplittableRandom(42);
        int n = Dsp.SAMPLE_RATE * 2;
        double[] amp = new double[n];
        for (int i = 0; i < n; i++) amp[i] = 0.3;
        // Kick-like transients of random height and spacing, some closer together than the window.
        for (int hit = random.nextInt(50); hit < n; hit += 20 + random.nextInt(6_000)) {
            double height = 0.5 + random.nextDouble() * 3.0;
            for (int j = 0; j < 2_000 && hit + j < n; j++) amp[hit + j] = Math.max(amp[hit + j], height * Math.exp(-j / 400.0));
        }
        float[][] lr = new float[2][n];
        for (int i = 0; i < n; i++) {
            lr[0][i] = (float) (amp[i] * Math.sin(i * 0.013));
            lr[1][i] = (float) (amp[i] * (random.nextDouble() * 2 - 1));
        }
        double[] gain = Effects.limiterGain(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertTrue(maxStep(gain) <= MAX_STEP, "largest gain step " + maxStep(gain) + " exceeds " + MAX_STEP);
        Effects.limit(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertPeakSafe(lr);
    }

    @Test
    void peaksAtTheEdgesOfTheBufferAreLimited() {
        int n = 1_000;
        float[][] lr = stereo(n, i -> i == 0 || i == 5 || i == n - 1 ? 4.0 : 0.1);
        double[] gain = Effects.limiterGain(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertTrue(maxStep(gain) <= MAX_STEP, "largest gain step " + maxStep(gain));
        Effects.limit(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertPeakSafe(lr);
    }

    @Test
    void singleSampleSpikeIsBroughtExactlyToTheCeiling() {
        int n = 2_000;
        float[][] lr = stereo(n, i -> i == 1_000 ? -3.0 : 0.2);
        Effects.limit(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertEquals(-CEILING, lr[0][1_000], 1e-6);
        assertPeakSafe(lr);
    }

    @Test
    void materialBelowTheCeilingPassesUnchanged() {
        int n = Dsp.SAMPLE_RATE;
        float[][] lr = stereo(n, i -> 0.85 * CEILING * Math.sin(i * 0.02) * Math.cos(i * 0.0007));
        float[][] original = {lr[0].clone(), lr[1].clone()};
        double[] gain = Effects.limiterGain(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        for (int i = 0; i < n; i++) assertEquals(1.0, gain[i], 0.0, "gain at sample " + i);
        Effects.limit(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        for (int i = 0; i < n; i++) {
            assertEquals(original[0][i], lr[0][i], 0.0f);
            assertEquals(original[1][i], lr[1][i], 0.0f);
        }
    }

    @Test
    void gainRecoversAfterTheRelease() {
        int n = Dsp.SAMPLE_RATE;
        int end = 10_000;
        float[][] lr = stereo(n, i -> (i < end ? 3.0 : 0.3) * Math.sin(i * 0.05));
        double[] gain = Effects.limiterGain(lr[0], lr[1], CEILING, LOOKAHEAD, RELEASE);
        assertTrue(maxStep(gain) <= MAX_STEP, "largest gain step " + maxStep(gain));
        assertTrue(gain[end + (int) (0.04 * Dsp.SAMPLE_RATE)] < 0.9, "released too fast");
        assertTrue(gain[n - 1] > 0.999, "gain did not recover: " + gain[n - 1]);
    }

    @Test
    void masterOutputStaysUnderTheCeiling() {
        SplittableRandom random = new SplittableRandom(7);
        int n = Dsp.SAMPLE_RATE;
        float[][] lr = stereo(n, i -> (random.nextDouble() * 2 - 1) * (i % 11_025 < 800 ? 1.0 : 0.2));
        Effects.master(lr[0], lr[1], 6.0, 1.15, -1.0);
        assertPeakSafe(lr);
    }

    private static float[][] stereo(int n, java.util.function.IntToDoubleFunction signal) {
        float[][] lr = new float[2][n];
        for (int i = 0; i < n; i++) lr[0][i] = lr[1][i] = (float) signal.applyAsDouble(i);
        return lr;
    }

    private static double maxStep(double[] gain) {
        double max = 0;
        for (int i = 1; i < gain.length; i++) max = Math.max(max, Math.abs(gain[i] - gain[i - 1]));
        return max;
    }

    private static void assertPeakSafe(float[][] lr) {
        for (float[] channel : lr) {
            for (int i = 0; i < channel.length; i++) {
                assertTrue(Math.abs(channel[i]) <= CEILING, "sample " + i + " = " + channel[i] + " is above the ceiling " + CEILING);
            }
        }
    }
}
