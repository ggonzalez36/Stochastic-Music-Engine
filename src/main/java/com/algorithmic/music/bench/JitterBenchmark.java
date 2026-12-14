package com.algorithmic.music.bench;

import com.algorithmic.music.timing.PrecisionClock;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Measures the tick jitter of {@link PrecisionClock}: how late each tick fires, as reported by
 * {@link TickEvent#jitterNanos()}. A tick that the clock re-anchored after a stall keeps the slot
 * it missed, so its jitter still counts the full delay of the stall.
 *
 * <p>Runs the real clock with a listener that only stores the jitter in a preallocated array, so
 * the numbers describe the clock and the OS scheduler, not the voices or the MIDI driver. Warmup
 * ticks are discarded. Optional busy threads ({@code --load N}) compete with the clock thread for
 * the CPU, to show how the tail behaves on a loaded machine.
 *
 * <pre>
 * java -cp target/classes com.algorithmic.music.bench.JitterBenchmark [--bpm 133] [--ppq 24]
 *      [--ticks 10000] [--warmup 500] [--load 0] [--csv jitter.csv]
 * </pre>
 */
public final class JitterBenchmark {

    private static final double[] PERCENTILES = {50, 90, 99, 99.9};
    private static final long[] TAIL_THRESHOLDS_MICROS = {100, 500, 1_000, 2_000, 5_000};

    /** Keeps the JIT from removing the busy loop of a load thread. */
    private static volatile double loadSink;

    private JitterBenchmark() {
    }

    record Options(double bpm, int ppq, int ticks, int warmup, int load, Path csv) {

        static Options parse(String[] args) {
            double bpm = 133;
            int ppq = 24;
            int ticks = 10_000;
            int warmup = 500;
            int load = 0;
            Path csv = null;
            for (int i = 0; i < args.length; i++) {
                String flag = args[i];
                if (flag.equals("--help") || flag.equals("-h")) {
                    usage(null);
                }
                if (i + 1 >= args.length) {
                    usage("missing value for " + flag);
                }
                String value = args[++i];
                try {
                    switch (flag) {
                        case "--bpm" -> bpm = Double.parseDouble(value);
                        case "--ppq" -> ppq = Integer.parseInt(value);
                        case "--ticks" -> ticks = Integer.parseInt(value);
                        case "--warmup" -> warmup = Integer.parseInt(value);
                        case "--load" -> load = Integer.parseInt(value);
                        case "--csv" -> csv = Path.of(value);
                        default -> usage("unknown option " + flag);
                    }
                } catch (NumberFormatException e) {
                    usage("not a number for " + flag + ": " + value);
                }
            }
            if (!(bpm >= 20 && bpm <= 400)) usage("--bpm must be between 20 and 400");
            if (ppq <= 0) usage("--ppq must be positive");
            if (ticks < 100) usage("--ticks must be at least 100");
            if (warmup < 0) usage("--warmup must not be negative");
            if (load < 0) usage("--load must not be negative");
            return new Options(bpm, ppq, ticks, warmup, load, csv);
        }

        long tickPeriodNanos() {
            return Math.round(60_000_000_000.0 / (bpm * ppq));
        }
    }

    private static void usage(String error) {
        if (error != null) {
            System.err.println("[ERROR] " + error);
        }
        System.err.println("""
            Usage: JitterBenchmark [--bpm 133] [--ppq 24] [--ticks 10000] [--warmup 500] [--load 0] [--csv FILE]
              --bpm     tempo (default 133)
              --ppq     ticks per quarter note (default 24, the live shell; Main uses 4)
              --ticks   measured ticks after warmup (default 10000, so p99.9 rests on 10 ticks)
              --warmup  ticks discarded before measuring (default 500)
              --load    busy threads competing for the CPU (default 0)
              --csv     write every measured jitter in microseconds to FILE""");
        System.exit(error == null ? 0 : 2);
    }

    public static void main(String[] args) throws Exception {
        Options options = Options.parse(args);
        long[] jitter = new long[options.ticks()];
        int total = options.warmup() + options.ticks();
        CountDownLatch done = new CountDownLatch(1);
        int[] seen = {0};

        long periodNanos = options.tickPeriodNanos();
        double seconds = total * periodNanos / 1e9;
        System.out.printf(Locale.ROOT, "Jitter benchmark: %s %s (%s), %d CPUs, Java %s (%s)%n",
            System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch"),
            Runtime.getRuntime().availableProcessors(), System.getProperty("java.runtime.version"),
            System.getProperty("java.vm.name"));
        System.out.printf(Locale.ROOT, "Config: %.1f BPM, PPQ %d (tick every %.3f ms), %d warmup + %d measured ticks, load threads %d. Takes about %.0f s.%n",
            options.bpm(), options.ppq(), periodNanos / 1e6, options.warmup(), options.ticks(), options.load(), seconds);

        List<Thread> loadThreads = startLoad(options.load());
        long wallStart = System.nanoTime();
        long resyncs;
        try (PrecisionClock clock = new PrecisionClock(options.bpm(), options.ppq(), tick -> {
            int index = seen[0]++;
            if (index >= options.warmup() && index < total) {
                jitter[index - options.warmup()] = tick.jitterNanos();
            }
            if (index + 1 == total) {
                done.countDown();
            }
        })) {
            clock.start();
            if (!done.await((long) (seconds * 2) + 30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("clock did not deliver " + total + " ticks in time");
            }
            resyncs = clock.resyncCount();
        } finally {
            loadThreads.forEach(Thread::interrupt);
        }
        double wallSeconds = (System.nanoTime() - wallStart) / 1e9;

        if (options.csv() != null) {
            writeCsv(options.csv(), jitter);
        }
        Summary summary = Summary.of(jitter);
        System.out.println(summary.format());
        System.out.println(summary.tailLine() + " | timeline re-anchored " + resyncs + " times");
        int aboveP999 = jitter.length - Summary.rank(jitter.length, 99.9);
        System.out.printf(Locale.ROOT, "Wall time %.1f s. Percentiles use the nearest-rank method; only %d ticks are above p99.9.%n",
            wallSeconds, aboveP999);
        if (options.csv() != null) {
            System.out.println("Raw samples (µs): " + options.csv().toAbsolutePath());
        }
    }

    /** Jitter statistics in nanoseconds over one run. */
    record Summary(int samples, long min, double mean, long[] percentiles, long max, long[] tailCounts) {

        static Summary of(long[] jitterNanos) {
            long[] sorted = jitterNanos.clone();
            Arrays.sort(sorted);
            long sum = 0;
            for (long j : sorted) sum += j;
            long[] p = new long[PERCENTILES.length];
            for (int i = 0; i < PERCENTILES.length; i++) {
                p[i] = nearestRank(sorted, PERCENTILES[i]);
            }
            long[] tail = new long[TAIL_THRESHOLDS_MICROS.length];
            for (int i = 0; i < TAIL_THRESHOLDS_MICROS.length; i++) {
                long threshold = TAIL_THRESHOLDS_MICROS[i] * 1_000;
                for (long j : sorted) if (j > threshold) tail[i]++;
            }
            return new Summary(sorted.length, sorted[0], (double) sum / sorted.length, p, sorted[sorted.length - 1], tail);
        }

        /** Smallest sample such that at least {@code percentile}% of samples are at or below it. */
        static long nearestRank(long[] sorted, double percentile) {
            int rank = rank(sorted.length, percentile);
            return sorted[Math.clamp(rank - 1, 0, sorted.length - 1)];
        }

        /** 1-based nearest rank of {@code percentile} in {@code n} samples. */
        static int rank(int n, double percentile) {
            // 99.9 has no exact binary form: 99.9 / 100 * 1000 is 999.0000000000001, which ceil would
            // push one rank too high. The epsilon is far below one rank for any realistic n.
            return (int) Math.ceil(percentile / 100.0 * n - 1e-9);
        }

        String format() {
            StringBuilder line = new StringBuilder(String.format(Locale.ROOT,
                "ticks=%d min=%s mean=%s", samples, micros(min), micros(Math.round(mean))));
            for (int i = 0; i < PERCENTILES.length; i++) {
                line.append(String.format(Locale.ROOT, " p%s=%s", trim(PERCENTILES[i]), micros(percentiles[i])));
            }
            return line.append(" max=").append(micros(max)).toString();
        }

        String tailLine() {
            StringBuilder line = new StringBuilder("late ticks:");
            for (int i = 0; i < TAIL_THRESHOLDS_MICROS.length; i++) {
                line.append(String.format(Locale.ROOT, " >%s=%d", millisLabel(TAIL_THRESHOLDS_MICROS[i]), tailCounts[i]));
            }
            return line.toString();
        }

        private static String micros(long nanos) {
            return String.format(Locale.ROOT, "%.1fus", nanos / 1_000.0);
        }

        private static String trim(double value) {
            return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
        }

        private static String millisLabel(long micros) {
            return micros < 1_000 ? micros + "us" : (micros / 1_000) + "ms";
        }
    }

    private static List<Thread> startLoad(int threads) {
        List<Thread> started = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            started.add(Thread.ofPlatform().name("load-" + i).daemon(true).start(() -> {
                double x = 1.0;
                while (!Thread.currentThread().isInterrupted()) {
                    x = Math.sin(x) + 1.0;
                }
                loadSink = x;
            }));
        }
        return started;
    }

    private static void writeCsv(Path path, long[] jitterNanos) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(path, StandardCharsets.UTF_8))) {
            out.println("tick,jitter_us");
            for (int i = 0; i < jitterNanos.length; i++) {
                out.printf(Locale.ROOT, "%d,%.3f%n", i, jitterNanos[i] / 1_000.0);
            }
        }
    }
}
