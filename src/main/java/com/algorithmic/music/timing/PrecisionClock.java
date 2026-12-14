package com.algorithmic.music.timing;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;

/**
 * Sequencer clock with a drift-free absolute timeline.
 *
 * <p>Tick {@code k} is scheduled at {@code t0 + sum(tickLength)}, so processing latency on one
 * tick never accumulates into the next. Waiting is hybrid:
 * <ol>
 *     <li>{@link LockSupport#parkNanos(long)} for the bulk of the wait, freeing the CPU.</li>
 *     <li>A {@link Thread#onSpinWait()} loop for the final {@value #PARK_THRESHOLD_NANOS} ns, because
 *         OS timers (notably on Windows) overshoot a park by up to several milliseconds.</li>
 * </ol>
 *
 * <p>If the clock falls behind by a whole tick and more than {@value #MAX_CATCH_UP_NANOS} ns (a GC
 * pause, a suspended laptop, a slow listener), it does not fire the overdue ticks back to back.
 * It re-anchors the timeline instead: the overdue tick fires now and the following ticks keep
 * their normal spacing from it. The music pauses for the length of the stall and resumes without
 * a burst of stacked notes, and no tick is lost, so voices that act on a given tick (a bar line, a
 * hot swap) still see it. {@link #resyncCount()} reports how often this happened.
 *
 * <p>The loop runs on a dedicated max-priority <em>platform</em> thread. A parked virtual thread is
 * resumed through the shared ForkJoinPool scheduler, which added milliseconds to the p99 in a 60 s
 * run on Windows. The priority is only a hint: Linux ignores it for unprivileged processes.
 *
 * <p>Jitter is not zero. The OS can preempt the clock thread, so the tail depends on the scheduler
 * and the load on the machine. {@link com.algorithmic.music.bench.JitterBenchmark} measures it.
 */
public final class PrecisionClock implements AutoCloseable {

    /**
     * Final spin window. Costs up to 2 ms of one core per tick: about 2% at 133 BPM and PPQ 4, and
     * about 11% at PPQ 24 (the live shell).
     */
    static final long PARK_THRESHOLD_NANOS = 2_000_000L;

    /**
     * Lateness up to which overdue ticks are still fired on the old timeline (catching up). Above it,
     * and at least one tick late, the timeline is re-anchored. Well above normal scheduling jitter,
     * below an audible stumble.
     */
    static final long MAX_CATCH_UP_NANOS = 20_000_000L;

    /** Lowest tempo the clock accepts. */
    public static final double MIN_BPM = 1.0;
    /** Highest tempo the clock accepts; far above music, low enough that a tick never rounds to 0 ns. */
    public static final double MAX_BPM = 10_000.0;

    private final AtomicReference<Double> bpmReference;
    private final int ppq;
    private final Consumer<TickEvent> tickListener;
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile Thread clockThread;
    private long startNanos;
    private long tickCounter = 0;
    private final AtomicLong resyncs = new AtomicLong();
    private final long maxCatchUpNanos;

    /**
     * @param initialBpm   Initial tempo in beats per minute (e.g. 130.0).
     * @param ppq          Pulses per quarter note (e.g. 4 for 16th-note ticks, or 24/96 for higher resolution).
     * @param tickListener Listener invoked on every clock tick, on the clock thread.
     */
    public PrecisionClock(double initialBpm, int ppq, Consumer<TickEvent> tickListener) {
        this(initialBpm, ppq, tickListener, MAX_CATCH_UP_NANOS);
    }

    /** As the public constructor, with the lateness above which the timeline is re-anchored. */
    PrecisionClock(double initialBpm, int ppq, Consumer<TickEvent> tickListener, long maxCatchUpNanos) {
        checkBpm(initialBpm);
        this.maxCatchUpNanos = maxCatchUpNanos;
        if (ppq <= 0) throw new IllegalArgumentException("PPQ must be positive: " + ppq);
        this.bpmReference = new AtomicReference<>(initialBpm);
        this.ppq = ppq;
        this.tickListener = Objects.requireNonNull(tickListener, "tickListener must not be null");
    }

    /**
     * Starts the clock loop on a dedicated max-priority platform thread.
     */
    public synchronized void start() {
        if (running.compareAndSet(false, true)) {
            this.tickCounter = 0;
            this.resyncs.set(0);
            this.startNanos = System.nanoTime();

            this.clockThread = Thread.ofPlatform()
                .name("precision-clock")
                .daemon(true)
                .priority(Thread.MAX_PRIORITY)
                .start(this::runClockLoop);
        }
    }

    private void runClockLoop() {
        long targetNanos = startNanos;

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            double currentBpm = bpmReference.get();
            long nanosPerTick = computeNanosPerTick(currentBpm, ppq);
            targetNanos += nanosPerTick;

            waitAccurate(targetNanos);
            if (!running.get()) {
                break;
            }

            long actualNanos = System.nanoTime();
            long scheduledNanos = targetNanos;
            long behindNanos = actualNanos - targetNanos;
            if (behindNanos >= Math.max(nanosPerTick, maxCatchUpNanos)) {
                targetNanos = actualNanos;
                resyncs.incrementAndGet();
                System.err.printf("[PrecisionClock] %.1f ms behind: timeline re-anchored%n", behindNanos / 1e6);
            }
            // The event keeps the slot the tick missed, so its jitter still shows the stall.
            TickEvent event = new TickEvent(tickCounter++, scheduledNanos, actualNanos, currentBpm, ppq);

            try {
                tickListener.accept(event);
            } catch (Throwable t) {
                System.err.println("[PrecisionClock] Error in tick listener: " + t);
            }
        }
    }

    /**
     * Hybrid wait: parks until within the spin window, then spins with CPU hints.
     */
    private void waitAccurate(long targetNanos) {
        while (running.get()) {
            long remainingNanos = targetNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                break;
            }

            if (remainingNanos > PARK_THRESHOLD_NANOS) {
                LockSupport.parkNanos(remainingNanos - PARK_THRESHOLD_NANOS);
            } else {
                Thread.onSpinWait();
            }
        }
    }

    private static long computeNanosPerTick(double bpm, int ppq) {
        return Math.round(60_000_000_000.0 / (bpm * ppq));
    }

    /**
     * Updates the tempo in real time without stopping the sequencer.
     */
    public void setBpm(double newBpm) {
        checkBpm(newBpm);
        this.bpmReference.set(newBpm);
    }

    // Written as !(in range) so NaN, which fails every comparison, is rejected too.
    private static void checkBpm(double bpm) {
        if (!(bpm >= MIN_BPM && bpm <= MAX_BPM)) {
            throw new IllegalArgumentException("BPM must be a number between " + MIN_BPM + " and " + MAX_BPM + ": " + bpm);
        }
    }

    public double getBpm() {
        return bpmReference.get();
    }

    /** Times since {@link #start()} the timeline was re-anchored after the clock fell behind. */
    public long resyncCount() {
        return resyncs.get();
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Stops the clock and waits (up to one second) for the in-flight tick to finish, so callers can
     * send "all notes off" afterwards without a late NOTE_ON slipping through.
     */
    public void stop() {
        Thread thread;
        synchronized (this) {
            if (!running.compareAndSet(true, false)) {
                return;
            }
            thread = clockThread;
        }
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
            try {
                thread.join(1_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public void close() {
        stop();
    }
}
