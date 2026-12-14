package com.algorithmic.music.live;

import com.algorithmic.music.adapter.JavaSoundMidiAdapter;
import com.algorithmic.music.adapter.LoggingOutputAdapter;
import com.algorithmic.music.engine.ReactivePolyphonicEngine;
import com.algorithmic.music.port.OutputPort;

import java.awt.Desktop;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Live-coding shell: plays a {@code .live} script through MIDI and reloads it every time the file
 * is saved, so music is made by editing code while it plays.
 *
 * <pre>
 *   live [script.live] [--port "loopMIDI Port 1"] [--log]
 *
 *   --port NAME  MIDI output to use (default: first virtual port found, else the Java synth)
 *   --log        no MIDI: print every note instead (to test scripts without audio)
 * </pre>
 *
 * Type {@code help} at the {@code live>} prompt for the commands.
 */
public final class LiveShell {

    private static final String HELP = """
        Commands:
          load FILE        load a script and reload it automatically on every save
          new FILE         create a starter script and load it
          edit             open the current script in your default editor
          play | stop      start / stop playback (play restarts from bar 1)
          bpm N            change the tempo now (the script's bpm applies again on its next save)
          mute T [T..]     silence tracks         unmute T [T..]   bring them back
          solo T           only this track        unsolo           all tracks again
          status           what is playing        reload           re-read the script now
          wait SECONDS     pause the shell (for scripted demos)
          help | quit
        Edit and save the script: the change starts on the next bar (or the next
        'quantize' line). If the script has an error, the last good version keeps playing.""";

    private static final String STARTER = """
        # Starter live script. Save this file and the change plays on the next bar.
        # x hit  X accent  o ghost  . rest  _ hold   (one symbol = one 16th note)
        bpm 130
        key A minor
        quantize 1

        kick   x... x... x... x...
        clap   .... x... .... x...
        hat    xoxo Xoxo xoxo Xoxo   vel 70
        ohat   ..x. ..x. ..x. ..x.   vel 80
        bass   .xxx .xxx .xxx .xxx   notes 0            oct 1  vel 95
        # stab ...x .... ..x. ....   chords i VI III VII oct 4
        # lead x..x ..x. x..x .x..   notes 0 2 4 7 4   oct 4  len 1.5  cc 74 lfo 8 30 110
        """;

    private final ReactivePolyphonicEngine engine;
    private final LivePlayer player;
    private volatile Path script;
    private volatile long lastStamp;
    private volatile boolean running = true;

    private LiveShell(OutputPort port) {
        AtomicReference<ReactivePolyphonicEngine> engineRef = new AtomicReference<>();
        this.player = new LivePlayer(port, msg -> say(msg), bpm -> {
            ReactivePolyphonicEngine e = engineRef.get();
            if (e != null) e.setBpm(bpm);
        });
        this.engine = new ReactivePolyphonicEngine(130, LivePlayer.PPQ, List.of(player), port);
        engineRef.set(engine);
    }

    public static void main(String[] args) throws Exception {
        String scriptArg = null;
        String portName = null;
        boolean logOnly = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--log" -> logOnly = true;
                case "--port" -> portName = ++i < args.length ? args[i] : null;
                default -> scriptArg = args[i];
            }
        }

        OutputPort port;
        if (logOnly) {
            port = new LoggingOutputAdapter(true);
        } else if (portName != null) {
            String wanted = portName;
            port = JavaSoundMidiAdapter.createNamed(wanted).orElseThrow(
                () -> new IllegalArgumentException("MIDI port not found: " + wanted));
        } else {
            port = JavaSoundMidiAdapter.createAutoDetecting();
        }

        LiveShell shell = new LiveShell(port);
        Runtime.getRuntime().addShutdownHook(new Thread(shell.engine::close));
        System.out.println("Live shell ready. Type 'help' for commands.");
        if (scriptArg != null) shell.load(Path.of(scriptArg));
        shell.startWatcher();
        shell.repl();
        shell.engine.close();
        System.exit(0);
    }

    // ------------------------------------------------------------------ REPL

    private void repl() throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        while (running) {
            System.out.print("live> ");
            System.out.flush();
            String line = in.readLine();
            if (line == null) break;                       // end of input
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                execute(line);
            } catch (Exception e) {
                say("error: " + e.getMessage());
            }
        }
    }

    private void execute(String line) throws Exception {
        String[] parts = line.split("\\s+");
        String command = parts[0].toLowerCase(Locale.ROOT);
        String rest = line.substring(parts[0].length()).trim();
        switch (command) {
            case "help", "?" -> System.out.println(HELP);
            case "load" -> load(Path.of(requireArg(rest, "load FILE")));
            case "new" -> {
                Path file = Path.of(requireArg(rest, "new FILE"));
                if (Files.exists(file)) throw new IllegalArgumentException(file + " already exists; use load");
                Path parent = file.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(file, STARTER, StandardCharsets.UTF_8);
                say("created " + file);
                load(file);
            }
            case "edit" -> {
                if (script == null) throw new IllegalStateException("no script loaded");
                if (!Desktop.isDesktopSupported()) throw new IllegalStateException("no desktop editor available");
                Desktop.getDesktop().open(script.toFile());
            }
            case "reload" -> {
                if (script == null) throw new IllegalStateException("no script loaded");
                reload(true);
            }
            case "play" -> {
                if (player.program() == null) throw new IllegalStateException("load a script first");
                if (engine.isRunning()) {
                    say("already playing");
                } else {
                    player.reset();
                    player.applyPendingNow();
                    engine.start();
                }
            }
            case "stop" -> {
                if (engine.isRunning()) engine.stop(); else say("not playing");
            }
            case "bpm" -> engine.setBpm(parseBpm(requireArg(rest, "bpm N")));
            case "mute", "unmute" -> {
                for (String t : requireArg(rest, command + " TRACK").split("\\s+")) {
                    checkTrack(t);
                    player.mute(t, command.equals("mute"));
                }
                say(player.muted().isEmpty() ? "nothing muted" : "muted: " + String.join(", ", player.muted()));
            }
            case "solo" -> {
                String t = requireArg(rest, "solo TRACK");
                checkTrack(t);
                player.solo(t);
                say("solo: " + t);
            }
            case "unsolo" -> {
                player.solo(null);
                say("solo off");
            }
            case "status" -> status();
            case "wait" -> Thread.sleep(Math.round(Double.parseDouble(requireArg(rest, "wait SECONDS")) * 1000));
            case "quit", "exit" -> running = false;
            default -> say("unknown command '" + parts[0] + "' (type help)");
        }
    }

    private void status() {
        LiveProgram p = player.program();
        say((engine.isRunning() ? "playing" : "stopped") + " | bar " + (player.currentBar() + 1)
            + " | " + engine.getBpm() + " BPM | script " + (script == null ? "-" : script) + " v" + player.version());
        if (p == null) return;
        say("key " + p.key().displayName() + " (" + p.key().camelot() + ") | quantize " + p.quantizeBars()
            + " | swing " + p.swing() + " | transpose " + p.transpose());
        for (LiveTrack t : p.tracks()) {
            String name = t.name().toLowerCase(Locale.ROOT);
            String flag = player.soloed() != null ? (player.soloed().equals(name) ? "SOLO " : "     ")
                : player.muted().contains(name) ? "MUTE " : "     ";
            say(String.format(Locale.ROOT, "  %s%-8s ch %2d  %-6s %s", flag, t.name(), t.channel() + 1,
                t.kind().name().toLowerCase(Locale.ROOT), t.pattern()));
        }
    }

    private void checkTrack(String name) {
        LiveProgram p = player.program();
        if (p == null || p.tracks().stream().noneMatch(t -> t.name().equalsIgnoreCase(name))) {
            throw new IllegalArgumentException("no track named '" + name + "'");
        }
    }

    // ------------------------------------------------------------------ script loading

    private void load(Path file) throws IOException {
        if (!Files.exists(file)) throw new IllegalArgumentException("file not found: " + file);
        script = file;
        lastStamp = stamp(file);
        say("watching " + file.toAbsolutePath() + " (save it to apply changes)");
        reload(true);
    }

    private void reload(boolean explicit) {
        Path file = script;
        try {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            LiveProgram program = LiveScript.parse(source, player.latestProgram());
            player.submit(program);
            if (!engine.isRunning()) player.applyPendingNow();
        } catch (LiveScript.ScriptException e) {
            say("script error, " + e.getMessage() + (player.program() != null ? " (still playing the last good version)" : ""));
        } catch (IOException e) {
            if (explicit) say("cannot read " + file + ": " + e.getMessage());
        }
    }

    /** Polls the script for saves; editors often replace the file, which a poll handles well. */
    private void startWatcher() {
        Thread.ofPlatform().daemon(true).name("live-script-watcher").start(() -> {
            while (running) {
                try {
                    Thread.sleep(200);
                    Path file = script;
                    if (file == null || !Files.exists(file)) continue;
                    long now = stamp(file);
                    if (now != lastStamp) {
                        lastStamp = now;
                        Thread.sleep(60);                  // let the editor finish writing
                        reload(false);
                    }
                } catch (InterruptedException e) {
                    return;
                } catch (IOException ignored) {
                    // file briefly missing during an editor's save: try again next poll
                }
            }
        });
    }

    private static long stamp(Path file) throws IOException {
        return Files.getLastModifiedTime(file).toMillis() * 31 + Files.size(file);
    }

    static double parseBpm(String text) {
        double bpm;
        try {
            bpm = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("bpm: '" + text + "' is not a number");
        }
        if (!LiveScript.isValidBpm(bpm)) {
            throw new IllegalArgumentException("bpm must be between " + (int) LiveScript.MIN_BPM + " and " + (int) LiveScript.MAX_BPM);
        }
        return bpm;
    }

    private static String requireArg(String rest, String usage) {
        if (rest.isEmpty()) throw new IllegalArgumentException("usage: " + usage);
        return rest;
    }

    private static void say(String message) {
        System.out.println("[live] " + message);
    }
}
