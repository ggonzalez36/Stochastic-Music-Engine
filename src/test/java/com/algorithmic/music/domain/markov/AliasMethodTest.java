package com.algorithmic.music.domain.markov;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AliasMethodTest {

    private static final int DRAWS = 100_000;

    @Test
    void equalWeightsSampleUniformly() {
        Map<String, Double> weights = Map.of("A", 1.0, "B", 1.0, "C", 1.0, "D", 1.0);
        Map<String, Integer> counts = sample(AliasMethod.fromWeights(weights), new SplittableRandom(1));

        for (String key : weights.keySet()) {
            double ratio = (double) counts.get(key) / DRAWS;
            assertEquals(0.25, ratio, 0.02, () -> "frequency of " + key);
        }
    }

    @Test
    void skewedWeightsKeepTheirRatio() {
        AliasMethod<String> sampler = AliasMethod.fromWeights(Map.of("COMMON", 9.0, "RARE", 1.0));
        Map<String, Integer> counts = sample(sampler, new SplittableRandom(2));

        assertEquals(0.9, (double) counts.get("COMMON") / DRAWS, 0.02);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3})
    void unevenWeightsMatchTheirProbabilities(long seed) {
        // Weights that do not divide evenly exercise the small/large table pairing.
        Map<Integer, Double> weights = new LinkedHashMap<>();
        double[] w = {5, 1, 0.5, 3, 0.5};
        double total = 10;
        for (int i = 0; i < w.length; i++) weights.put(i, w[i]);
        Map<Integer, Integer> counts = sample(AliasMethod.fromWeights(weights), new SplittableRandom(seed));

        for (int i = 0; i < w.length; i++) {
            double expected = w[i] / total;
            double observed = (double) counts.getOrDefault(i, 0) / DRAWS;
            // 5 standard deviations of a binomial proportion: never flaky, still catches a wrong table.
            double tolerance = 5 * Math.sqrt(expected * (1 - expected) / DRAWS);
            assertEquals(expected, observed, tolerance, "frequency of item " + i);
        }
    }

    @Test
    void zeroWeightItemIsNeverSampled() {
        Map<String, Integer> counts = sample(AliasMethod.fromWeights(Map.of("ON", 1.0, "OFF", 0.0)), new SplittableRandom(3));

        assertEquals(DRAWS, counts.get("ON"));
        assertTrue(!counts.containsKey("OFF"));
    }

    @Test
    void singleItemAlwaysReturnsIt() {
        AliasMethod<String> sampler = AliasMethod.fromWeights(Map.of("ONLY", 0.3));

        assertEquals(1, sampler.size());
        assertEquals("ONLY", sampler.sample(new SplittableRandom(4)));
    }

    @Test
    void sameSeedGivesTheSameSequence() {
        AliasMethod<Integer> sampler = AliasMethod.fromWeights(Map.of(1, 1.0, 2, 2.0, 3, 3.0));

        assertEquals(draws(sampler, 7), draws(sampler, 7));
        assertNotEquals(draws(sampler, 7), draws(sampler, 8));
    }

    @Test
    void rejectsInvalidWeights() {
        assertThrows(IllegalArgumentException.class, () -> AliasMethod.fromWeights(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> AliasMethod.fromWeights(Map.of("A", -1.0)));
        assertThrows(IllegalArgumentException.class, () -> AliasMethod.fromWeights(Map.of("A", Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> AliasMethod.fromWeights(Map.of("A", 0.0, "B", 0.0)));
        assertThrows(NullPointerException.class, () -> AliasMethod.fromWeights(null));
    }

    private static <T> Map<T, Integer> sample(AliasMethod<T> sampler, SplittableRandom random) {
        Map<T, Integer> counts = new HashMap<>();
        for (int i = 0; i < DRAWS; i++) counts.merge(sampler.sample(random), 1, Integer::sum);
        return counts;
    }

    private static List<Integer> draws(AliasMethod<Integer> sampler, long seed) {
        SplittableRandom random = new SplittableRandom(seed);
        return IntStream.range(0, 50).mapToObj(_ -> sampler.sample(random)).toList();
    }
}
