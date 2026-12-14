
package com.algorithmic.music.timing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real clock thread. Assertions use the scheduled timeline and tick order only, never the
 * measured jitter, so they hold on a loaded CI machine.
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
class PrecisionClockTest {

    /** 1500 BPM at PPQ 4 is a 10 ms tick: fast tests, still above the 2 ms spin window. */
    private static final double FAST_BPM = 1500;
    private static final int PPQ = 4;

    /** Grid tests turn stall recovery off, so a hiccup on a busy CI runner cannot move the grid. */
    private static final long NO_RESYNC = Long.MAX_VALUE;

    private static long nanosPerTick(double bpm) {
        return Math.round(60_000_000_000.0 / (bpm * PPQ));
    }

    @Test
    void ticksAreConsecutiveOnAnAbsoluteGrid() throws Exception {
        List<TickEvent> ticks = run(FAST_BPM, 10, (_, _) -> { });

        for (int i = 0; i < ticks.size(); i++) {
            TickEvent t = ticks.get(i);
            assertEquals(i, t.tickIndex());
            assertEquals(PPQ, t.ppq());
            assertTrue(t.actualNanos() >= t.scheduledNanos(), "a tick must never fire early");
            if (i > 0) {
                // Drift-free: the grid advances by exactly one tick length, however late the previous tick was.
                assertEquals(nanosPerTick(FAST_BPM), t.scheduledNanos() - ticks.get(i - 1).scheduledNanos());
            }
        }
    }

    @Test
    void tempoChangeAppliesFromTheNextTick() throws Exception {
        double slower = FAST_BPM / 2;
        List<TickEvent> ticks = run(FAST_BPM, 8, (clock, t) -> {
            if (t.tickIndex() == 3) clock.setBpm(slower);
        });

        for (int i = 1; i < ticks.size(); i++) {
            double bpm = i <= 3 ? FAST_BPM : slower;
            assertEquals(bpm, ticks.get(i).bpm(), "bpm of tick " + i);
            assertEquals(nanosPerTick(bpm), ticks.get(i).scheduledNanos() - ticks.get(i - 1).scheduledNanos(), "length of tick " + i);
        }
    }

    @Test
    void listenerErrorDoesNotStopTheClock() throws Exception {
        List<TickEvent> ticks = run(FAST_BPM, 6, (_, t) -> {
            if (t.tickIndex() == 2) throw new IllegalStateException("boom (expected by the test)");
        });

        assertEquals(6, ticks.size());
    }

    @Test
    void noTickAfterStopReturns() throws Exception {
        List<TickEvent> ticks = new CopyOnWriteArrayList<>();
        CountDownLatch started = new CountDownLatch(3);
        PrecisionClock clock = new PrecisionClock(FAST_BPM, PPQ, t -> {
            ticks.add(t);
            started.countDown();
        });
        clock.start();
        assertTrue(started.await(5, TimeUnit.SECONDS));

        clock.stop();
        int afterStop = ticks.size();
        Thread.sleep(5 * nanosPerTick(FAST_BPM) / 1_000_000);

        assertFalse(clock.isRunning());
        assertEquals(afterStop, ticks.size(), "the clock ticked after stop() returned");
    }

    @Test
    void stopFromInsideTheListenerDoesNotDeadlock() throws Exception {
        AtomicReference<PrecisionClock> ref = new AtomicReference<>();
        CountDownLatch stopped = new CountDownLatch(1);
        PrecisionClock clock = new PrecisionClock(FAST_BPM, PPQ, t -> {
            if (t.tickIndex() == 2) {
                ref.get().stop();
                stopped.countDown();
            }
        });
        ref.set(clock);
        clock.start();

        assertTrue(stopped.await(5, TimeUnit.SECONDS));
        assertFalse(clock.isRunning());
    }

    @Test
    void rejectsNonPositiveTempoAndResolution() {
        assertThrows(IllegalArgumentException.class, () -> new PrecisionClock(0, PPQ, _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new PrecisionClock(-120, PPQ, _ -> { }));
        assertThrows(IllegalArgumentException.class, () -> new PrecisionClock(120, 0, _ -> { }));
        assertThrows(NullPointerException.class, () -> new PrecisionClock(120, PPQ, null));
        try (PrecisionClock clock = new PrecisionClock(120, PPQ, _ -> { })) {
            assertThrows(IllegalArgumentException.class, () -> clock.setBpm(0));
            assertEquals(120, clock.getBpm());
        }
    }

    @ParameterizedTest
    @ValueSource(doubles = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.5, 10_001, 1e9})
    void rejectsTemposThatWouldBreakTheTickLength(double bpm) {
        assertThrows(IllegalArgumentException.class, () -> new PrecisionClock(bpm, PPQ, _ -> { }));
        try (PrecisionClock clock = new PrecisionClock(120, PPQ, _ -> { })) {
            assertThrows(IllegalArgumentException.class, () -> clock.setBpm(bpm));
            assertEquals(120, clock.getBpm(), "a rejected tempo must not replace the current one");
        }
    }

    @Test
    void acceptsTheWholeAllowedRange() {
        try (PrecisionClock clock = new PrecisionClock(PrecisionClock.MIN_BPM, 96, _ -> { })) {
            clock.setBpm(PrecisionClock.MAX_BPM);
            assertEquals(PrecisionClock.MAX_BPM, clock.getBpm());
        }
    }

    @Test
    void stallReanchorsTheTimelineInsteadOfFiringABurst() throws Exception {
        // 120 BPM, PPQ 8: one tick every 62.5 ms. The listener blocks for 300 ms on tick 3, so
        // ticks 4..7 are overdue when it returns.
        long tickNanos = 62_500_000L;
        List<TickEvent> ticks = new CopyOnWriteArrayList<>();
        List<Long> times = new CopyOnWriteArrayList<>();
        long[] stallEnd = new long[1];
        CountDownLatch done = new CountDownLatch(10);
        PrecisionClock clock = new PrecisionClock(120, 8, t -> {
            ticks.add(t);
            times.add(System.nanoTime());
            if (t.tickIndex() == 3) {
                sleepMillis(300);
                stallEnd[0] = System.nanoTime();
            }
            done.countDown();
        });
        try (clock) {
            clock.start();
            assertTrue(done.await(5, TimeUnit.SECONDS));
        }

        assertTrue(clock.resyncCount() >= 1, "the stall was not detected");
        for (int i = 0; i < ticks.size(); i++) assertEquals(i, ticks.get(i).tickIndex(), "no tick may be lost");

        // Without re-anchoring, the four overdue ticks fire back to back right after the stall.
        long burstWindow = stallEnd[0] + tickNanos / 2;
        long firedInBurst = times.stream().filter(t -> t >= stallEnd[0] && t < burstWindow).count();
        assertTrue(firedInBurst <= 1, firedInBurst + " ticks fired within half a tick of the stall ending");
        // The re-anchored tick still reports how late it was, so jitter statistics see the stall.
        assertTrue(ticks.get(4).jitterNanos() >= 200_000_000L,
            "tick 4 must report the stall, jitter " + ticks.get(4).jitterNanos() / 1e6 + " ms");
        // The timeline resumes on a normal grid after the stall, counted from the re-anchored tick:
        // a re-anchored tick may keep the scheduled time it missed (so the stall stays visible in
        // its jitter) or take its firing time, and a busy CI runner can stall the clock again. A
        // gap is on-grid if it is one tick from the previous tick's scheduled or firing time, and
        // gaps that leave the grid may not outnumber the re-anchors beyond the first.
        int onGrid = 0;
        int offGrid = 0;
        for (int i = 4; i + 1 < ticks.size(); i++) {
            TickEvent tick = ticks.get(i);
            long next = ticks.get(i + 1).scheduledNanos();
            if (next - tick.scheduledNanos() == tickNanos || next - tick.actualNanos() == tickNanos) {
                onGrid++;
            } else {
                offGrid++;
            }
        }
        assertTrue(onGrid > 0, "no tick after the stall kept the normal spacing");
        long extraStalls = clock.resyncCount() - 1;
        assertTrue(offGrid <= extraStalls,
            offGrid + " gaps left the grid after the stall, but the clock only re-anchored "
                + extraStalls + " more times");
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private interface Listener {
        void onTick(PrecisionClock clock, TickEvent tick);
    }

    /** Runs a clock until {@code count} ticks have fired, then stops it and returns those ticks. */
    private static List<TickEvent> run(double bpm, int count, Listener listener) throws InterruptedException {
        List<TickEvent> ticks = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(count);
        AtomicReference<PrecisionClock> ref = new AtomicReference<>();
        Consumer<TickEvent> consumer = t -> {
            if (t.tickIndex() >= count) return;
            ticks.add(t);
            done.countDown();
            listener.onTick(ref.get(), t);
        };
        try (PrecisionClock clock = new PrecisionClock(bpm, PPQ, consumer, NO_RESYNC)) {
            ref.set(clock);
            clock.start();
            assertTrue(done.await(5, TimeUnit.SECONDS), "only " + ticks.size() + " of " + count + " ticks fired");
        }
        return List.copyOf(ticks);
    }
}

