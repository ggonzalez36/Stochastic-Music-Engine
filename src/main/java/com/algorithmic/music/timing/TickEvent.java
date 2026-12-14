package com.algorithmic.music.timing;

/**
 * High-resolution sequencer tick notification event.
 *
 * @param tickIndex      Monotonically increasing tick counter (0, 1, 2, ...).
 * @param scheduledNanos Scheduled epoch timestamp according to absolute mathematical grid. After a
 *                       stall this is the slot the tick missed, so {@link #jitterNanos()} shows the stall.
 * @param actualNanos    Actual dispatch timestamp sampled with System.nanoTime().
 * @param bpm            Current tempo in beats per minute.
 * @param ppq            Pulses (ticks) per quarter note (e.g., 4 for 16th-note grid).
 */
public record TickEvent(
    long tickIndex,
    long scheduledNanos,
    long actualNanos,
    double bpm,
    int ppq
) {

    /**
     * Latency jitter: discrepancy between scheduled tick time and actual execution time in nanoseconds.
     */
    public long jitterNanos() {
        return actualNanos - scheduledNanos;
    }

    /**
     * Latency jitter in microseconds.
     */
    public double jitterMicros() {
        return jitterNanos() / 1_000.0;
    }

    /**
     * Beat index within the current measure (e.g., 0.0, 0.25, 0.5, 0.75 in 4/4 meter with 16th subdivisions).
     */
    public double beatPosition() {
        return (double) (tickIndex % (ppq * 4)) / ppq;
    }

    /**
     * Index of the 16th-note step within the current 4/4 bar, in {@code [0..15]}, or {@code -1}
     * when this tick falls between 16th-note boundaries (possible when {@code ppq > 4}).
     * Lets step-sequenced voices work at any PPQ instead of assuming one tick per 16th.
     */
    public int sixteenthInBar() {
        long tickInBar = tickIndex % (ppq * 4L);
        long scaled = tickInBar * 4;
        if (scaled % ppq != 0) {
            return -1;
        }
        return (int) (scaled / ppq);
    }

    /**
     * Checks if this tick falls on a quarter-note downbeat (quarter beat boundary).
     */
    public boolean isDownbeat() {
        return (tickIndex % ppq) == 0;
    }

    /**
     * Checks if this tick falls on the first beat of a 4/4 measure (bar start).
     */
    public boolean isBarStart() {
        return (tickIndex % (ppq * 4)) == 0;
    }
}
