package com.algorithmic.music.audio;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Send effects and the master chain: Freeverb-style reverb, ping-pong delay, mono low end,
 * level, saturation and a look-ahead peak limiter.
 */
final class Effects {

    private Effects() {}

    // ------------------------------------------------------------------ reverb (Freeverb)

    private static final int[] COMBS = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    private static final int[] ALLPASSES = {556, 441, 341, 225};
    private static final int STEREO_SPREAD = 23;

    /**
     * Reverb of a mono send, returned as {left, right}. The two channels are computed in parallel.
     */
    static float[][] reverb(float[] send, double roomSize, double damping, double wet) {
        Dsp.OnePole lowCut = new Dsp.OnePole();
        float[] input = new float[send.length];
        for (int i = 0; i < send.length; i++) {
            input[i] = (float) (lowCut.highpass(send[i], 280) * 0.015);   // keep the low end out of the room
        }
        java.util.concurrent.CompletableFuture<float[]> right = java.util.concurrent.CompletableFuture.supplyAsync(
            () -> tone(freeverbChannel(input, STEREO_SPREAD, roomSize, damping), wet));
        float[] left = tone(freeverbChannel(input, 0, roomSize, damping), wet);
        return new float[][]{left, right.join()};
    }

    private static float[] tone(float[] channel, double wet) {
        Dsp.OnePole lp = new Dsp.OnePole();
        for (int i = 0; i < channel.length; i++) channel[i] = (float) (lp.lowpass(channel[i], 7_000) * wet);
        return channel;
    }

    private static float[] freeverbChannel(float[] input, int spread, double roomSize, double damping) {
        int n = input.length;
        float[] out = new float[n];
        for (int c : COMBS) {
            float[] buffer = new float[c + spread];
            int index = 0;
            double store = 0;
            for (int i = 0; i < n; i++) {
                double y = buffer[index];
                store = y * (1 - damping) + store * damping;
                buffer[index] = (float) (input[i] + store * roomSize);
                if (++index >= buffer.length) index = 0;
                out[i] += (float) y;
            }
        }
        for (int a : ALLPASSES) {
            float[] buffer = new float[a + spread];
            int index = 0;
            for (int i = 0; i < n; i++) {
                double buffered = buffer[index];
                double x = out[i];
                buffer[index] = (float) (x + buffered * 0.5);
                out[i] = (float) (buffered - x);
                if (++index >= buffer.length) index = 0;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ delay

    /**
     * Ping-pong delay of a mono send, filtered in the feedback loop so repeats get darker.
     * Returns the wet signal as {left, right}.
     */
    static float[][] pingPong(float[] send, double delaySeconds, double feedback, double wet) {
        int d = (int) Math.round(delaySeconds * Dsp.SAMPLE_RATE);
        int n = send.length;
        float[] bufL = new float[n];
        float[] bufR = new float[n];
        float[] left = new float[n];
        float[] right = new float[n];
        Dsp.OnePole lpL = new Dsp.OnePole();
        Dsp.OnePole lpR = new Dsp.OnePole();
        Dsp.OnePole hpL = new Dsp.OnePole();
        Dsp.OnePole hpR = new Dsp.OnePole();
        for (int i = 0; i < n; i++) {
            double fromL = i >= d ? bufL[i - d] : 0;
            double fromR = i >= d ? bufR[i - d] : 0;
            // Input enters the left line; each line feeds the other, so repeats bounce L, R, L...
            double inL = send[i] + fromR * feedback;
            double inR = fromL * feedback;
            bufL[i] = (float) hpL.highpass(lpL.lowpass(inL, 3_500), 250);
            bufR[i] = (float) hpR.highpass(lpR.lowpass(inR, 3_500), 250);
            left[i] = (float) (fromL * wet);
            right[i] = (float) (fromR * wet);
        }
        return new float[][]{left, right};
    }

    // ------------------------------------------------------------------ master

    /** Keeps everything below {@code cutoff} Hz in mono (side channel high-passed). */
    static void monoLowEnd(float[] left, float[] right, double cutoff) {
        Dsp.OnePole hp1 = new Dsp.OnePole();
        Dsp.OnePole hp2 = new Dsp.OnePole();
        Dsp.OnePole dc = new Dsp.OnePole();
        Dsp.OnePole dcR = new Dsp.OnePole();
        for (int i = 0; i < left.length; i++) {
            double l = dc.highpass(left[i], 22);
            double r = dcR.highpass(right[i], 22);
            double mid = (l + r) * 0.5;
            double side = hp2.highpass(hp1.highpass((l - r) * 0.5, cutoff), cutoff);
            left[i] = (float) (mid + side);
            right[i] = (float) (mid - side);
        }
    }

    /** RMS in dBFS of the loudest window of {@code windowSeconds}. */
    static double loudestRmsDb(float[] left, float[] right, double windowSeconds) {
        int window = (int) (windowSeconds * Dsp.SAMPLE_RATE);
        double best = 0;
        for (int start = 0; start + window <= left.length; start += window / 2) {
            double sum = 0;
            for (int i = start; i < start + window; i++) sum += left[i] * left[i] + right[i] * right[i];
            best = Math.max(best, Math.sqrt(sum / (2.0 * window)));
        }
        return 20 * Math.log10(Math.max(best, 1e-9));
    }

    /** Gain, soft saturation, then a look-ahead limiter with the given ceiling. */
    static void master(float[] left, float[] right, double gainDb, double drive, double ceilingDb) {
        double gain = Dsp.dbToGain(gainDb);
        for (int i = 0; i < left.length; i++) {
            left[i] = (float) Dsp.saturate(left[i] * gain, drive);
            right[i] = (float) Dsp.saturate(right[i] * gain, drive);
        }
        limit(left, right, Dsp.dbToGain(ceilingDb), 0.004, 0.08);
    }

    /**
     * Look-ahead limiter. The gain for each sample is the smallest gain needed anywhere in the next
     * {@code lookahead} seconds, followed by an exponential release, then averaged over the same
     * window. The average turns each drop into a straight ramp that starts {@code lookahead} early
     * and reaches the needed gain exactly at the peak, so the gain never steps and never ends above
     * what a sample needs.
     */
    static void limit(float[] left, float[] right, double ceiling, double lookahead, double release) {
        double[] gain = limiterGain(left, right, ceiling, lookahead, release);
        for (int i = 0; i < left.length; i++) {
            left[i] = clamp((float) (left[i] * gain[i]), ceiling);
            right[i] = clamp((float) (right[i] * gain[i]), ceiling);
        }
    }

    /** Rounding to float can land one ulp past the ceiling; pull such samples back. */
    private static float clamp(float sample, double ceiling) {
        float c = (float) ceiling;
        if (c > ceiling) c = Math.nextDown(c);
        return Math.max(-c, Math.min(c, sample));
    }

    /** The per-sample gain {@link #limit} applies, without changing the input. */
    static double[] limiterGain(float[] left, float[] right, double ceiling, double lookahead, double release) {
        int n = left.length;
        int window = Math.max(1, (int) (lookahead * Dsp.SAMPLE_RATE));
        // Index k of the padded arrays is sample k - (window - 1); samples before the start need no reduction.
        int pad = window - 1;
        int len = n + pad;
        double[] needed = new double[len];
        for (int k = 0; k < len; k++) {
            int i = k - pad;
            double peak = i < 0 ? 0 : Math.max(Math.abs(left[i]), Math.abs(right[i]));
            needed[k] = peak > ceiling ? ceiling / peak : 1.0;
        }
        // held[k] = smallest gain needed over samples k .. k + window - 1.
        double[] held = new double[len];
        Deque<Integer> mins = new ArrayDeque<>();
        for (int k = len - 1; k >= 0; k--) {
            while (!mins.isEmpty() && needed[mins.peekLast()] >= needed[k]) mins.pollLast();
            mins.addLast(k);
            while (mins.peekFirst() > k + window - 1) mins.pollFirst();
            held[k] = needed[mins.peekFirst()];
        }
        // Release: follow drops at once, recover exponentially. Never rises above held[k].
        double releaseCoeff = Math.exp(-1.0 / (release * Dsp.SAMPLE_RATE));
        double env = 1.0;
        for (int k = 0; k < len; k++) {
            env = held[k] <= env ? held[k] : held[k] + (env - held[k]) * releaseCoeff;
            held[k] = env;
        }
        // Moving average over the window ending at sample i. Every value in it covers sample i, so the
        // average is never above needed[i]; the final min only absorbs rounding in the running sum.
        double[] gain = new double[n];
        double sum = 0;
        for (int k = 0; k < pad; k++) sum += held[k];
        for (int i = 0; i < n; i++) {
            int k = i + pad;
            sum += held[k];
            gain[i] = Math.min(sum / window, needed[k]);
            sum -= held[i];
        }
        return gain;
    }
}
