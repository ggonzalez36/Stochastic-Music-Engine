package com.algorithmic.music.timing;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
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
 * <p>The loop runs on a dedicated max-priority <em>platform</em> thread. A parked virtual thread is
 * resumed through the shared ForkJoinPool scheduler; on Windows that measured a p99 jitter of
 * several milliseconds, against about 0.3 ms for a platform thread with a 2 ms spin window.
 */
public final class PrecisionClock implements AutoCloseable {

    /** Final spin window. Costs about 2 ms of one core per tick (~2% at 133 BPM, PPQ 4). */
    static final long PARK_THRESHOLD_NANOS = 2_000_000L;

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

    /**
     * @param initialBpm   Initial tempo in beats per minute (e.g. 130.0).
     * @param ppq          Pulses per quarter note (e.g. 4 for 16th-note ticks, or 24/96 for higher resolution).
     * @param tickListener Listener invoked on every clock tick, on the clock thread.
     */
    public PrecisionClock(double initialBpm, int ppq, Consumer<TickEvent> tickListener) {
        checkBpm(initialBpm);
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
            targetNanos += computeNanosPerTick(currentBpm, ppq);

            waitAccurate(targetNanos);
            if (!running.get()) {
                break;
            }

            long actualNanos = System.nanoTime();
            TickEvent event = new TickEvent(tickCounter++, targetNanos, actualNanos, currentBpm, ppq);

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
