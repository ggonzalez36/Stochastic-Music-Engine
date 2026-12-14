package com.algorithmic.music.engine;

import com.algorithmic.music.domain.model.Duration;
import com.algorithmic.music.domain.model.NoteEvent;
import com.algorithmic.music.domain.model.Pitch;
import com.algorithmic.music.domain.model.Velocity;
import com.algorithmic.music.domain.model.VoiceType;
import com.algorithmic.music.port.OutputPort;
import com.algorithmic.music.timing.TickEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Runs the engine on its real clock against a recording {@link OutputPort}. Assertions check the
 * order and count of messages, not their timing.
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
class ReactivePolyphonicEngineTest {

    private static final double BPM = 600;          // 25 ms per tick at PPQ 4
    private static final int PPQ = 4;
    private static final Pitch C4 = Pitch.of("C", 4);
    private static final Pitch E4 = Pitch.of("E", 4);

    /** A one-16th note (25 ms here) on {@code pitch} on each of the given ticks. */
    private static VoiceGenerator voice(Pitch pitch, long... ticks) {
        return voice(pitch, Duration.SIXTEENTH, ticks);
    }

    private static VoiceGenerator voice(Pitch pitch, Duration length, long... ticks) {
        return script(t -> {
            for (long at : ticks) {
                if (t.tickIndex() == at) {
                    return List.of(NoteEvent.of(VoiceType.LEAD, pitch, Velocity.F, length, at));
                }
            }
            return List.of();
        });
    }

    private static VoiceGenerator script(Function<TickEvent, List<NoteEvent>> onTick) {
        return new VoiceGenerator() {
            @Override public VoiceType voiceType() { return VoiceType.LEAD; }
            @Override public List<NoteEvent> onTick(TickEvent tick) { return onTick.apply(tick); }
            @Override public void reset() { }
        };
    }

    @Test
    void eachNoteIsOneNoteOnFollowedByOneNoteOff() {
        Recorder port = new Recorder();
        try (ReactivePolyphonicEngine engine = new ReactivePolyphonicEngine(BPM, PPQ, List.of(voice(C4, 0)), port)) {
            engine.start();
            await(() -> port.messages.contains("off 0 60"));
        }

        assertEquals(List.of("on 0 60", "off 0 60"), port.notes());
    }

    @Test
    void retriggeredKeyIsReleasedFirstAndItsStaleNoteOffIsDropped() throws InterruptedException {
        Recorder port = new Recorder();
        // A whole note (400 ms) on tick 0 is still sounding when tick 1 (25 ms) triggers the same key.
        VoiceGenerator voice = voice(C4, Duration.WHOLE, 0, 1);
        try (ReactivePolyphonicEngine engine = new ReactivePolyphonicEngine(BPM, PPQ, List.of(voice), port)) {
            engine.start();
            await(() -> port.notes().size() >= 4);
            // The first note's own NOTE_OFF falls due before the second's; if it were sent it would be a 5th message.
            Thread.sleep(100);
        }

        assertEquals(List.of("on 0 60", "off 0 60", "on 0 60", "off 0 60"), port.notes());
    }

    @Test
    void failingVoiceDoesNotSilenceTheOthers() {
        Recorder port = new Recorder();
        VoiceGenerator broken = script(_ -> { throw new IllegalStateException("boom (expected by the test)"); });
        try (ReactivePolyphonicEngine engine = new ReactivePolyphonicEngine(BPM, PPQ, List.of(broken, voice(E4, 0)), port)) {
            engine.start();
            await(() -> port.messages.contains("on 0 64"));
        }
    }

    @Test
    void closeSilencesEverythingOnceAndClosesThePortOnce() {
        Recorder port = new Recorder();
        ReactivePolyphonicEngine engine = new ReactivePolyphonicEngine(BPM, PPQ, List.of(voice(C4, 0)), port);
        engine.start();
        await(() -> port.messages.contains("on 0 60"));

        engine.close();
        engine.close();

        assertTrue(port.messages.contains("all off"));
        assertEquals(1, port.messages.stream().filter("close"::equals).count());
        assertEquals("close", port.messages.getLast());
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) fail("condition not met within 5 s");
            Thread.onSpinWait();
        }
    }

    /** Records every message as a short string, in arrival order. */
    private static final class Recorder implements OutputPort {
        final List<String> messages = new CopyOnWriteArrayList<>();

        List<String> notes() {
            return messages.stream().filter(m -> m.startsWith("on ") || m.startsWith("off ")).toList();
        }

        @Override public void send(NoteEvent e) { messages.add("on " + e.channel() + " " + e.pitch().midiNumber()); }
        @Override public void noteOn(int channel, Pitch pitch, Velocity velocity) { messages.add("noteOn " + channel + " " + pitch.midiNumber()); }
        @Override public void noteOff(int channel, Pitch pitch) { messages.add("off " + channel + " " + pitch.midiNumber()); }
        @Override public void allNotesOff() { messages.add("all off"); }
        @Override public void close() { messages.add("close"); }
    }
}
