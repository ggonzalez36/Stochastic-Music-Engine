package com.algorithmic.music.render;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.compose.Key;
import com.algorithmic.music.compose.Scale;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code --variants K} renders seeds N .. N+K-1, so adjacent seeds must give unrelated streams,
 * not the same stream shifted by a few draws.
 */
class ScoreRandomTest {

    /** Stream names the genre composers use. */
    private static final List<String> STREAMS = List.of("hats", "perc", "fills", "lead", "riff", "acid");
    private static final int DRAWS = 4_096;
    private static final int MAX_SHIFT = 16;

    private static Score score(long seed) {
        Arrangement arrangement = new Arrangement(List.of(Section.of("intro", Section.Kind.INTRO, 72, 0.5)));
        return new Score(arrangement, Key.of("A", Scale.NATURAL_MINOR), 128, seed);
    }

    private static long[] longs(long seed, String stream, int n) {
        SplittableRandom random = score(seed).random(stream);
        long[] values = new long[n];
        for (int i = 0; i < n; i++) values[i] = random.nextLong();
        return values;
    }

    private static double[] doubles(long seed, String stream, int n) {
        SplittableRandom random = score(seed).random(stream);
        double[] values = new double[n];
        for (int i = 0; i < n; i++) values[i] = random.nextDouble();
        return values;
    }

    /** True when {@code b} is {@code a} with its first {@code shift} values dropped, or the reverse. */
    private static boolean shiftedCopy(long[] a, long[] b, int shift) {
        boolean bFollowsA = true;
        boolean aFollowsB = true;
        for (int i = 0; i + shift < a.length; i++) {
            if (a[i + shift] != b[i]) bFollowsA = false;
            if (b[i + shift] != a[i]) aFollowsB = false;
        }
        return bFollowsA || aFollowsB;
    }

    private static double correlation(double[] a, double[] b, int lag) {
        int n = a.length - lag;
        double meanA = 0;
        double meanB = 0;
        for (int i = 0; i < n; i++) {
            meanA += a[i + lag];
            meanB += b[i];
        }
        meanA /= n;
        meanB /= n;
        double cov = 0;
        double varA = 0;
        double varB = 0;
        for (int i = 0; i < n; i++) {
            double da = a[i + lag] - meanA;
            double db = b[i] - meanB;
            cov += da * db;
            varA += da * da;
            varB += db * db;
        }
        return cov / Math.sqrt(varA * varB);
    }

    @Test
    void adjacentSeedsAreNotShiftedCopiesOfEachOther() {
        for (String stream : STREAMS) {
            for (long seed = 1; seed <= 32; seed++) {
                long[] a = longs(seed, stream, 64);
                long[] b = longs(seed + 1, stream, 64);
                for (int shift = 0; shift <= MAX_SHIFT; shift++) {
                    assertFalse(shiftedCopy(a, b, shift),
                        "seed " + (seed + 1) + " repeats seed " + seed + " shifted by " + shift + " in '" + stream + "'");
                }
            }
        }
    }

    @Test
    void adjacentSeedsAreDecorrelatedAtEveryShift() {
        // For 4,096 independent uniforms the correlation has a standard deviation of about 0.016.
        double limit = 0.08;
        for (String stream : STREAMS) {
            for (long seed = 1; seed <= 8; seed++) {
                double[] a = doubles(seed, stream, DRAWS);
                double[] b = doubles(seed + 1, stream, DRAWS);
                for (int lag = 0; lag <= MAX_SHIFT; lag++) {
                    double r = correlation(a, b, lag);
                    assertTrue(Math.abs(r) < limit,
                        "seeds " + seed + "/" + (seed + 1) + " '" + stream + "' lag " + lag + ": r = " + r);
                    double reverse = correlation(b, a, lag);
                    assertTrue(Math.abs(reverse) < limit,
                        "seeds " + (seed + 1) + "/" + seed + " '" + stream + "' lag " + lag + ": r = " + reverse);
                }
            }
        }
    }

    @Test
    void streamsOfOneSeedDiffer() {
        assertNotEquals(longs(1, "lead", 1)[0], longs(1, "riff", 1)[0]);
        assertNotEquals(longs(1, "hats", 1)[0], longs(1, "perc", 1)[0]);
    }

    @Test
    void mixIsTheSplitMix64Finalizer() {
        // Reference outputs of Vigna's splitmix64.c started from state 0: next() adds the golden
        // gamma and then applies this finalizer.
        long gamma = 0x9E3779B97F4A7C15L;
        assertEquals(0xE220A8397B1DCDAFL, Seeds.mix(gamma));
        assertEquals(0x6E789E6AA1B965F4L, Seeds.mix(2 * gamma));
        assertEquals(0x06C45D188009454FL, Seeds.mix(3 * gamma));
    }
}
