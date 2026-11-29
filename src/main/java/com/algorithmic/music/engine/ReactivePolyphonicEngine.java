package com.algorithmic.music.engine;

import com.algorithmic.music.domain.model.NoteEvent;
import com.algorithmic.music.port.OutputPort;
import com.algorithmic.music.timing.PrecisionClock;
import com.algorithmic.music.timing.TickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * Polyphonic engine that drives the voice generators from the {@link PrecisionClock} and sends
 * the resulting notes to an {@link OutputPort}.
 *
 * <p>Concurrency model:
 * <ul>
 *     <li><b>Clock thread:</b> on every tick, evaluates all voices in order and dispatches their
 *         NOTE_ONs. Voices only do O(1) work per tick, so evaluating them in sequence is cheaper and
 *         more predictable than forking threads per tick.</li>
 *     <li><b>Note-offs:</b> each note gets a short-lived virtual thread that parks for the note's gate
 *         length and then sends NOTE_OFF.</li>
 *     <li><b>Per-key bookkeeping:</b> if a key (channel + pitch) is retriggered while still sounding,
 *         the old note is released first and its pending NOTE_OFF is cancelled, so a late NOTE_OFF can
 *         never cut a newer note of the same pitch.</li>
 * </ul>
 */
public final class ReactivePolyphonicEngine implements AutoCloseable {

    private static final double GATE_RATIO = 0.92;
    private static final int KEYS = 16 * 128;

    private final PrecisionClock clock;
    private final List<VoiceGenerator> voices;
    private final OutputPort outputPort;
    private final int ppq;
    private final Consumer<TickEvent> tickHook;

    private final ReentrantLock keyLock = new ReentrantLock();
    private final long[] keyGeneration = new long[KEYS];
    private final boolean[] keySounding = new boolean[KEYS];
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public ReactivePolyphonicEngine(
        double bpm,
        int ppq,
        List<VoiceGenerator> voices,
        OutputPort outputPort,
        Consumer<TickEvent> tickHook
    ) {
        if (bpm <= 0.0) throw new IllegalArgumentException("BPM must be positive: " + bpm);
        if (ppq <= 0) throw new IllegalArgumentException("PPQ must be positive: " + ppq);
        this.ppq = ppq;
        this.voices = List.copyOf(voices);
        this.outputPort = Objects.requireNonNull(outputPort, "outputPort must not be null");
        this.tickHook = tickHook;
        this.clock = new PrecisionClock(bpm, ppq, this::onTick);
    }

    public ReactivePolyphonicEngine(
        double bpm,
        int ppq,
        List<VoiceGenerator> voices,
        OutputPort outputPort
    ) {
        this(bpm, ppq, voices, outputPort, null);
    }

    public void start() {
        System.out.printf("[Engine] Starting Reactive Polyphonic Engine (Voices: %d | BPM: %.1f | PPQ: %d)%n",
            voices.size(), clock.getBpm(), ppq);
        clock.start();
    }

    /**
     * Tick callback, run on the clock thread.
     */
    private void onTick(TickEvent tick) {
        if (tickHook != null) {
            try {
                tickHook.accept(tick);
            } catch (Exception e) {
                System.err.println("[Engine] Error in tick hook: " + e);
            }
        }

        List<NoteEvent> tickEvents = new ArrayList<>();
        for (VoiceGenerator voice : voices) {
            try {
                tickEvents.addAll(voice.onTick(tick));
            } catch (Exception e) {
                System.err.println("[Engine] Error in voice " + voice.voiceType() + ": " + e);
            }
        }

        for (NoteEvent event : tickEvents) {
            dispatchNoteEvent(event, tick.bpm());
        }
    }

    /**
     * Sends the note (one NOTE_ON through {@link OutputPort#send}) and schedules its NOTE_OFF.
     */
    private void dispatchNoteEvent(NoteEvent event, double bpm) {
        if (event.isRest()) return;

        int key = event.channel() * 128 + event.pitch().midiNumber();
        long generation;

        keyLock.lock();
        try {
            if (keySounding[key]) {
                // Retrigger: release the previous note now; its pending NOTE_OFF becomes stale.
                outputPort.noteOff(event.channel(), event.pitch());
            }
            generation = ++keyGeneration[key];
            keySounding[key] = true;
            outputPort.send(event);
        } finally {
            keyLock.unlock();
        }

        long gateNanos = Math.round(event.duration().toNanos(bpm) * GATE_RATIO);

        Thread.ofVirtual()
            .name("note-off-" + event.channel() + "-" + event.pitch().midiNumber())
            .start(() -> {
                LockSupport.parkNanos(gateNanos);
                releaseIfCurrent(event, key, generation);
            });
    }

    private void releaseIfCurrent(NoteEvent event, int key, long generation) {
        keyLock.lock();
        try {
            if (keySounding[key] && keyGeneration[key] == generation) {
                keySounding[key] = false;
                outputPort.noteOff(event.channel(), event.pitch());
            }
        } finally {
            keyLock.unlock();
        }
    }

    public void setBpm(double newBpm) {
        clock.setBpm(newBpm);
        System.out.println("[Engine] Tempo adjusted to: " + newBpm + " BPM");
    }

    public double getBpm() {
        return clock.getBpm();
    }

    public boolean isRunning() {
        return clock.isRunning();
    }

    /**
     * Stops the clock (waiting for the current tick), then silences every channel.
     */
    public void stop() {
        boolean wasRunning = clock.isRunning();
        clock.stop();
        keyLock.lock();
        try {
            java.util.Arrays.fill(keySounding, false);
            outputPort.allNotesOff();
        } finally {
            keyLock.unlock();
        }
        if (wasRunning) {
            System.out.println("[Engine] Engine stopped. Sent All Notes Off.");
        }
    }

    /**
     * Stops the engine and closes the output port. Safe to call more than once.
     */
    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            stop();
            outputPort.close();
        }
    }
}
