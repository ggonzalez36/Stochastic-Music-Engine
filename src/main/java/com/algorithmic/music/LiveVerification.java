package com.algorithmic.music;

import com.algorithmic.music.domain.model.NoteEvent;
import com.algorithmic.music.domain.model.Pitch;
import com.algorithmic.music.domain.model.Velocity;
import com.algorithmic.music.live.LivePlayer;
import com.algorithmic.music.live.LiveProgram;
import com.algorithmic.music.live.LiveScript;
import com.algorithmic.music.port.OutputPort;
import com.algorithmic.music.timing.TickEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Checks the live-coding language and player without real-time timing: the clock is simulated
 * tick by tick, so results are exact. Main-based like the other verification programs.
 *
 * <pre>java -cp bin com.algorithmic.music.LiveVerification</pre>
 */
public final class LiveVerification {

    private static final int BAR = LivePlayer.PPQ * 4;

    public static void main(String[] args) throws Exception {
        System.out.println(">>> RUNNING LIVE-CODING VERIFICATION\n");
        examplesParse();
        errorsPointAtTheLine();
        hotSwapWaitsForTheBarLine();
        quantizeWaitsForItsLine();
        muteAndSolo();
        swingDelaysOffbeats();
        harmonyStaysInKey();
        controllersFollowTheLfo();
        System.out.println("\n>>> ALL LIVE-CODING CHECKS PASSED");
    }

    private static void examplesParse() throws Exception {
        Path dir = Path.of("live");
        if (!Files.isDirectory(dir)) {
            System.out.println("[SKIP] example scripts (run from the project root to include them)");
            return;
        }
        int count = 0;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".live")).sorted().toList()) {
                LiveProgram program = LiveScript.parse(Files.readString(p));
                check(!program.tracks().isEmpty(), p + " has no tracks");
                count++;
            }
        }
        check(count >= 5, "expected the five genre examples, found " + count);
        System.out.println("[PASS] " + count + " example scripts parse");
    }

    private static void errorsPointAtTheLine() {
        expectError("bpm 130\nkick x... x...\nbass .xxx notes", 3, "notes needs");
        expectError("kick x... x... velo 90", 1, "neither a step pattern");
        expectError("bpm 130\n\nlead x..x", 3, "needs notes, chords or arp");
        expectError("key H minor", 1, "Unknown tonic");
        expectError("kick x...\nkick x.x.", 2, "defined twice");
        expectError("stab x... chords i IX", 1, "unknown chord numeral");
        expectError("hat xqxo", 1, "neither a step pattern");
        System.out.println("[PASS] script errors report the right line and a clear message");
    }

    private static void hotSwapWaitsForTheBarLine() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        player.submit(LiveScript.parse("kick x... x... x... x..."));
        c.run(player, 0, BAR + BAR / 2);                       // 1.5 bars of version 1
        player.submit(LiveScript.parse("kick x... x... x... x...\nclap .... x... .... x..."));
        c.notes.clear();
        c.run(player, BAR + BAR / 2, BAR * 2);                 // rest of bar 2: still version 1
        check(c.count(39) == 0, "the edit must not start mid-bar");
        c.run(player, BAR * 2, BAR * 3);                       // bar 3: version 2
        check(c.count(39) == 2, "the edit must start on the next bar (2 claps), got " + c.count(39));
        check(player.version() == 2, "version should be 2");
        System.out.println("[PASS] saved edits start exactly on the next bar line");
    }

    private static void quantizeWaitsForItsLine() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        player.submit(LiveScript.parse("kick x... x... x... x..."));
        c.run(player, 0, BAR);
        player.submit(LiveScript.parse("quantize 4\nkick x... x... x... x...\nclap .... x... .... x..."));
        c.notes.clear();
        c.run(player, BAR, BAR * 4);                           // bars 2-4: waiting for bar 5
        check(c.count(39) == 0, "quantize 4 must wait for the 4-bar line");
        c.run(player, BAR * 4, BAR * 5);
        check(c.count(39) == 2, "quantize 4 change should play from bar 5");
        System.out.println("[PASS] quantize holds edits until the next N-bar line");
    }

    private static void muteAndSolo() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        player.submit(LiveScript.parse("kick x... x... x... x...\nhat ..x. ..x. ..x. ..x."));
        player.mute("HAT", true);
        c.run(player, 0, BAR);
        check(c.count(42) == 0 && c.count(36) == 4, "mute must silence only the hat");
        player.mute("hat", false);
        player.solo("hat");
        c.notes.clear();
        c.run(player, BAR, BAR * 2);
        check(c.count(42) == 4 && c.count(36) == 0, "solo must leave only the hat");
        System.out.println("[PASS] mute and solo act immediately and by name (case-insensitive)");
    }

    private static void swingDelaysOffbeats() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        player.submit(LiveScript.parse("swing 75\nhat xxxx xxxx xxxx xxxx"));
        c.run(player, 0, BAR);
        int step = LivePlayer.PPQ / 4;
        for (NoteEvent n : c.notes) {
            long inBar = n.scheduledTick() % BAR;
            long stepIndex = inBar / step;
            long offset = inBar - stepIndex * step;
            check(stepIndex % 2 == 0 ? offset == 0 : offset == step / 2, "swing 75 must delay odd 16ths by half a step");
        }
        check(c.notes.size() == 16, "16 hats expected");
        System.out.println("[PASS] swing delays every second 16th");
    }

    private static void harmonyStaysInKey() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        LiveProgram program = LiveScript.parse("""
            key D minor
            bass .xxx .xxx .xxx .xxx roots i VI III VII oct 1
            pad  x___ ____ ____ ____ chords i7 VI7 III7 VII7 oct 3 len 16
            arp  xxxx xxxx xxxx xxxx arp i VI III VII oct 4
            """);
        player.submit(program);
        c.run(player, 0, BAR * 4);
        int[] expectedRoots = {2, 10, 5, 0};                    // D Bb F C
        for (NoteEvent n : c.notes) {
            check(program.key().contains(n.pitch().midiNumber()), "note " + n.pitch() + " is outside D minor");
            if (n.channel() == program.tracks().get(0).channel()) {
                int bar = (int) (n.scheduledTick() / BAR);
                check(n.pitch().pitchClass() == expectedRoots[bar], "bass must play the chord root in bar " + (bar + 1));
            }
        }
        long padNotesBar1 = c.notes.stream().filter(n -> n.channel() == program.tracks().get(1).channel()
            && n.scheduledTick() < BAR).count();
        check(padNotesBar1 == 4, "a seventh chord has 4 notes, got " + padNotesBar1);
        System.out.println("[PASS] roots, seventh chords and arps follow the progression in key");
    }

    private static void controllersFollowTheLfo() throws Exception {
        Capture c = new Capture();
        LivePlayer player = c.player();
        player.submit(LiveScript.parse("lead x... x... x... x... notes 0 cc 74 lfo 4 20 120"));
        c.run(player, 0, BAR * 4);
        check(!c.controls.isEmpty(), "LFO must send CC 74");
        int min = c.controls.stream().mapToInt(v -> v[2]).min().orElseThrow();
        int max = c.controls.stream().mapToInt(v -> v[2]).max().orElseThrow();
        check(min <= 22 && max >= 118, "LFO must sweep 20..120, swept " + min + ".." + max);
        check(c.controls.stream().allMatch(v -> v[1] == 74), "only CC 74 expected");
        System.out.println("[PASS] cc lfo sweeps its range on the track's channel");
    }

    // ------------------------------------------------------------------ helpers

    /** Simulated clock + capturing output. */
    private static final class Capture implements OutputPort {
        final List<NoteEvent> notes = new ArrayList<>();
        final List<int[]> controls = new ArrayList<>();

        LivePlayer player() {
            return new LivePlayer(this, msg -> { }, bpm -> { });
        }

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

    private static void expectError(String script, int line, String fragment) {
        try {
            LiveScript.parse(script);
        } catch (LiveScript.ScriptException e) {
            check(e.line() == line, "expected error on line " + line + ", got: " + e.getMessage());
            check(e.getMessage().contains(fragment), "expected '" + fragment + "' in: " + e.getMessage());
            return;
        }
        throw new AssertionError("script should have failed: " + script.replace('\n', '|'));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
