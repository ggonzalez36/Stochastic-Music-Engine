package com.algorithmic.music;

import com.algorithmic.music.adapter.JavaSoundMidiAdapter;
import com.algorithmic.music.adapter.LoggingOutputAdapter;
import com.algorithmic.music.live.LiveShell;
import com.algorithmic.music.port.OutputPort;

/**
 * Entry point of the live-coding shell: parses the command line, opens the MIDI output and hands
 * it to {@link LiveShell}.
 *
 * <pre>
 *   live [script.live] [--port "loopMIDI Port 1"] [--log]
 *
 *   --port NAME  MIDI output to use (default: first virtual port found, else the Java synth)
 *   --log        no MIDI: print every note instead (to test scripts without audio)
 * </pre>
 */
public final class LiveMain {

    private LiveMain() {}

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

        LiveShell.run(port, scriptArg);
    }
}
