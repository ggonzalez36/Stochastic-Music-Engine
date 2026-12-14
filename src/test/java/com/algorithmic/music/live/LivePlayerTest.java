package com.algorithmic.music.live;

import com.algorithmic.music.domain.model.NoteEvent;
import com.algorithmic.music.domain.model.Pitch;
import com.algorithmic.music.domain.model.Velocity;
import com.algorithmic.music.port.OutputPort;
import com.algorithmic.music.timing.TickEvent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives {@link LivePlayer} with a simulated clock, tick by tick, so timing results are exact and
 * no real-time thread or MIDI device is involved.
 */
class LivePlayerTest {

    private static final int BAR = LivePlayer.PPQ * 4;
    private static final int KICK = 36;
    private static final int CLAP = 39;
    private static final int HAT = 42;

    private final Capture c = new Capture();
    private final LivePlayer player = new LivePlayer(c, _ -> { }, _ -> { });

    @Test
    void savedEditStartsOnTheNextBarLine() throws Exception {
        player.submit(LiveScript.parse("kick x... x... x... x..."));
        c.run(player, 0, BAR + BAR / 2);
        player.submit(LiveScript.parse("kick x... x... x... x...\nclap .... x... .... x..."));
        c.notes.clear();

        c.run(player, BAR + BAR / 2, BAR * 2);
        assertEquals(0, c.count(CLAP), "the edit must not start mid-bar");
        c.run(player, BAR * 2, BAR * 3);
        assertEquals(2, c.count(CLAP), "the edit must start on the next bar");
        assertEquals(2, player.version());
    }

    @Test
    void quantizeHoldsTheEditUntilItsLine() throws Exception {
        player.submit(LiveScript.parse("kick x... x... x... x..."));
        c.run(player, 0, BAR);
        player.submit(LiveScript.parse("quantize 4\nkick x... x... x... x...\nclap .... x... .... x..."));
        c.notes.clear();

        c.run(player, BAR, BAR * 4);
        assertEquals(0, c.count(CLAP), "quantize 4 must wait for the 4-bar line");
        c.run(player, BAR * 4, BAR * 5);
        assertEquals(2, c.count(CLAP), "quantize 4 change should play from bar 5");
    }

    @Test
    void muteAndSoloActImmediatelyByName() throws Exception {
        player.submit(LiveScript.parse("kick x... x... x... x...\nhat ..x. ..x. ..x. ..x."));
        player.mute("HAT", true);
        c.run(player, 0, BAR);
        assertEquals(0, c.count(HAT), "mute must silence the hat");
        assertEquals(4, c.count(KICK), "mute must leave the kick");

        player.mute("hat", false);
        player.solo("hat");
        c.notes.clear();
        c.run(player, BAR, BAR * 2);
        assertEquals(4, c.count(HAT), "solo must leave the hat");
        assertEquals(0, c.count(KICK), "solo must silence the kick");
    }

    @Test
    void swingDelaysEverySecondSixteenth() throws Exception {
        player.submit(LiveScript.parse("swing 75\nhat xxxx xxxx xxxx xxxx"));
        c.run(player, 0, BAR);
        int step = LivePlayer.PPQ / 4;

        assertEquals(16, c.notes.size());
        for (NoteEvent n : c.notes) {
            long inBar = n.scheduledTick() % BAR;
            long stepIndex = inBar / step;
            long offset = inBar - stepIndex * step;
            assertEquals(stepIndex % 2 == 0 ? 0 : step / 2, offset, "swing 75 at step " + stepIndex);
        }
    }

    @Test
    void rootsChordsAndArpsFollowTheProgressionInKey() throws Exception {
        LiveProgram program = LiveScript.parse("""
            key D minor
            bass .xxx .xxx .xxx .xxx roots i VI III VII oct 1
            pad  x___ ____ ____ ____ chords i7 VI7 III7 VII7 oct 3 len 16
            arp  xxxx xxxx xxxx xxxx arp i VI III VII oct 4
            """);
        player.submit(program);
        c.run(player, 0, BAR * 4);
        int[] expectedRoots = {2, 10, 5, 0};                    // D Bb F C
        int bassChannel = program.tracks().get(0).channel();
        int padChannel = program.tracks().get(1).channel();

        for (NoteEvent n : c.notes) {
            assertTrue(program.key().contains(n.pitch().midiNumber()), "note " + n.pitch() + " is outside D minor");
            if (n.channel() == bassChannel) {
                int bar = (int) (n.scheduledTick() / BAR);
                assertEquals(expectedRoots[bar], n.pitch().pitchClass(), "bass root in bar " + (bar + 1));
            }
        }
        long padNotesBar1 = c.notes.stream().filter(n -> n.channel() == padChannel && n.scheduledTick() < BAR).count();
        assertEquals(4, padNotesBar1, "a seventh chord has 4 notes");
    }

    @Test
    void ccLfoSweepsItsRange() throws Exception {
        player.submit(LiveScript.parse("lead x... x... x... x... notes 0 cc 74 lfo 4 20 120"));
        c.run(player, 0, BAR * 4);

        assertFalse(c.controls.isEmpty(), "LFO must send CC 74");
        int min = c.controls.stream().mapToInt(v -> v[2]).min().orElseThrow();
        int max = c.controls.stream().mapToInt(v -> v[2]).max().orElseThrow();
        assertTrue(min <= 22 && max >= 118, "LFO must sweep 20..120, swept " + min + ".." + max);
        assertTrue(c.controls.stream().allMatch(v -> v[1] == 74), "only CC 74 expected");
    }

    @Test
    void aFailingTrackDoesNotSilenceTheOthers() throws Exception {
        LiveProgram valid = LiveScript.parse("kick x... x... x... x...\nstab x... chords VI oct 4");
        // The parser rejects oct 0 for this chord, so build the broken track directly: it stands
        // for any track that throws while playing.
        List<LiveTrack> tracks = new ArrayList<>(valid.tracks());
        LiveTrack stab = tracks.get(1);
        tracks.set(1, new LiveTrack(stab.name(), stab.line(), stab.kind(), stab.pattern(), stab.channel(),
            stab.drumNote(), stab.degrees(), stab.chordRoots(), stab.chordVoices(), stab.barsPerChord(), 0,
            stab.velocity(), stab.lengthSteps(), stab.probability(), stab.controls()));
        List<String> log = new ArrayList<>();
        LivePlayer logged = new LivePlayer(c, log::add, _ -> { });
        logged.submit(new LiveProgram(valid.bpm(), valid.key(), 1, 50, 0, tracks));

        c.run(logged, 0, BAR * 2);

        assertEquals(8, c.count(KICK), "the kick must keep playing");
        assertEquals(8, c.notes.size(), "only the kick plays: " + c.notes);
        long errors = log.stream().filter(m -> m.contains("'stab'")).count();
        assertEquals(1, errors, "the failure is reported once, not on every tick: " + log);
        assertTrue(log.stream().anyMatch(m -> m.contains("line 2")), log.toString());
    }
    /** Simulated clock plus an output port that records what it receives. */
    private static final class Capture implements OutputPort {
        final List<NoteEvent> notes = new ArrayList<>();
        final List<int[]> controls = new ArrayList<>();

        void run(LivePlayer player, long fromTick, long toTick) {
            for (long t = fromTick; t < toTick; t++) {
                notes.addAll(player.onTick(new TickEvent(t, 0, 0, 130, LivePlayer.PPQ)));
            }
        }

        long count(int pitch) {
            return notes.stream().filter(n -> n.pitch().midiNumber() == pitch).count();
        }

        @Override public void send(NoteEvent event) { }
        @Override public void noteOn(int channel, Pitch pitch, Velocity velocity) { }
        @Override public void noteOff(int channel, Pitch pitch) { }
        @Override public void allNotesOff() { }
        @Override public void controlChange(int channel, int controller, int value) {
            controls.add(new int[]{channel, controller, value});
        }
        @Override public void close() { }
    }
}
