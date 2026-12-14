package com.algorithmic.music.bench;

import org.junit.jupiter.api.Test;

import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JitterBenchmarkTest {

    @Test
    void percentilesUseNearestRank() {
        // 1..1000 us, shuffled order must not matter.
        long[] nanos = LongStream.rangeClosed(1, 1000).map(i -> ((i * 7919) % 1000 + 1) * 1_000).toArray();

        JitterBenchmark.Summary summary = JitterBenchmark.Summary.of(nanos);

        assertEquals(1000, summary.samples());
        assertEquals(1_000, summary.min());
        assertEquals(1_000_000, summary.max());
        assertEquals(500_500, summary.mean(), 1e-6);
        assertArrayEquals(new long[] {500_000, 900_000, 990_000, 999_000}, summary.percentiles());
        // Ticks later than 100 us, 500 us, 1 ms, 2 ms, 5 ms.
        assertArrayEquals(new long[] {900, 500, 0, 0, 0}, summary.tailCounts());
    }

    @Test
    void smallSamplesClampTheRank() {
        long[] one = {42};
        assertEquals(42, JitterBenchmark.Summary.nearestRank(one, 0));
        assertEquals(42, JitterBenchmark.Summary.nearestRank(one, 99.9));
        assertEquals(2, JitterBenchmark.Summary.nearestRank(new long[] {1, 2, 3}, 50));
        assertEquals(3, JitterBenchmark.Summary.nearestRank(new long[] {1, 2, 3}, 67));
    }

    @Test
    void formatsMicroseconds() {
        JitterBenchmark.Summary summary = JitterBenchmark.Summary.of(new long[] {1_500, 2_500, 2_000_000});

        assertEquals("ticks=3 min=1.5us mean=668.0us p50=2.5us p90=2000.0us p99=2000.0us p99.9=2000.0us max=2000.0us",
            summary.format());
        assertEquals("late ticks: >100us=1 >500us=1 >1ms=1 >2ms=0 >5ms=0", summary.tailLine());
    }

    @Test
    void parsesOptionsWithDefaults() {
        JitterBenchmark.Options defaults = JitterBenchmark.Options.parse(new String[0]);
        assertEquals(new JitterBenchmark.Options(133, 24, 10_000, 500, 0, null), defaults);
        assertEquals(18_796_992, defaults.tickPeriodNanos());

        JitterBenchmark.Options custom = JitterBenchmark.Options.parse(
            new String[] {"--bpm", "120", "--ppq", "4", "--ticks", "200", "--warmup", "0", "--load", "2"});
        assertEquals(new JitterBenchmark.Options(120, 4, 200, 0, 2, null), custom);
        assertEquals(125_000_000, custom.tickPeriodNanos());
    }
}
