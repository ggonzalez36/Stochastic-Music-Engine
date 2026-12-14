package com.algorithmic.music.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Preview noise generators are seeded with small numbers and must still start like white noise. */
class NoiseSeedTest {

    private static double[] samples(long seed, int n) {
        Dsp.Noise noise = new Dsp.Noise(seed);
        double[] values = new double[n];
        for (int i = 0; i < n; i++) values[i] = noise.next();
        return values;
    }

    @Test
    void smallSeedsDoNotStartPinnedAtMinusOne() {
        for (long seed = 0; seed < 64; seed++) {
            double first = samples(seed, 1)[0];
            assertTrue(first > -0.999, "seed " + seed + " starts at " + first);
        }
    }
}
