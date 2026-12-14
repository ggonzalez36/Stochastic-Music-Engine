package com.algorithmic.music.timing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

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
        try (PrecisionClock clock = new PrecisionClock(bpm, PPQ, consumer)) {
            ref.set(clock);
            clock.start();
            assertTrue(done.await(5, TimeUnit.SECONDS), "only " + ticks.size() + " of " + count + " ticks fired");
        }
        return List.copyOf(ticks);
    }
}
