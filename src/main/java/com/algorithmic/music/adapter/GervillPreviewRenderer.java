package com.algorithmic.music.adapter;

import com.algorithmic.music.port.MidiFile;
import com.algorithmic.music.port.MidiPreviewRenderer;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.MidiUnavailableException;
import javax.sound.midi.Receiver;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Synthesizer;
import javax.sound.midi.Track;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * {@link MidiPreviewRenderer} on the JDK's built-in Gervill synthesizer: renders a quick General
 * MIDI preview WAV faster than real time. It is only a sketch for checking structure and groove:
 * the release version is produced in the DAW with real synths and samples.
 *
 * <p>Gervill's offline API ({@code AudioSynthesizer.openStream}) lives in a JDK-internal package,
 * so the JVM must run with {@code --add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED}
 * (the render scripts pass it).
 */
public final class GervillPreviewRenderer implements MidiPreviewRenderer {

    public static final String REQUIRED_JVM_FLAG = "--add-exports java.desktop/com.sun.media.sound=ALL-UNNAMED";
    private static final float SAMPLE_RATE = 44_100f;
    private static final double TAIL_SECONDS = 2.0;

    @Override
    public void renderWav(MidiFile midi, double bpm, Path out) throws IOException {
        try {
            renderWav(JavaSoundMidiFileWriter.toSequence(midi), bpm, out.toFile());
        } catch (MidiUnavailableException | InvocationTargetException e) {
            throw new IOException("GM preview failed: " + e.getMessage(), e);
        }
    }

    private static void renderWav(Sequence sequence, double bpm, File out)
        throws IOException, MidiUnavailableException, InvocationTargetException {
        Synthesizer synth = MidiSystem.getSynthesizer();
        Class<?> audioSynthesizer;
        Method openStream;
        try {
            audioSynthesizer = Class.forName("com.sun.media.sound.AudioSynthesizer");
            openStream = audioSynthesizer.getMethod("openStream", AudioFormat.class, Map.class);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Gervill offline rendering is not available in this JDK", e);
        }
        if (!audioSynthesizer.isInstance(synth)) {
            throw new IllegalStateException("Default synthesizer is not Gervill: " + synth.getDeviceInfo().getName());
        }

        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 2, true, false);
        AudioInputStream stream;
        try {
            stream = (AudioInputStream) openStream.invoke(synth, format, null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Run the JVM with " + REQUIRED_JVM_FLAG + " to render previews", e);
        }

        try {
            Receiver receiver = synth.getReceiver();
            double microsPerTick = 60_000_000.0 / bpm / sequence.getResolution();
            long lastMicros = 0;
            for (Timed e : collect(sequence)) {
                long micros = Math.round(e.tick() * microsPerTick);
                receiver.send(e.message(), micros);
                lastMicros = Math.max(lastMicros, micros);
            }
            long frames = (long) ((lastMicros / 1_000_000.0 + TAIL_SECONDS) * SAMPLE_RATE);
            File parent = out.getAbsoluteFile().getParentFile();
            if (parent != null) parent.mkdirs();
            try (AudioInputStream limited = new AudioInputStream(stream, format, frames)) {
                AudioSystem.write(limited, AudioFileFormat.Type.WAVE, out);
            }
        } finally {
            synth.close();
        }
    }

    private record Timed(long tick, int track, int index, MidiMessage message) {}

    /** All channel messages of all tracks in time order (each track's own order kept at equal ticks). */
    private static List<Timed> collect(Sequence sequence) {
        List<Timed> all = new ArrayList<>();
        Track[] tracks = sequence.getTracks();
        for (int t = 0; t < tracks.length; t++) {
            for (int i = 0; i < tracks[t].size(); i++) {
                MidiEvent ev = tracks[t].get(i);
                if (ev.getMessage() instanceof ShortMessage && !(ev.getMessage() instanceof MetaMessage)) {
                    all.add(new Timed(ev.getTick(), t, i, ev.getMessage()));
                }
            }
        }
        all.sort(Comparator.comparingLong(Timed::tick).thenComparingInt(Timed::track).thenComparingInt(Timed::index));
        return all;
    }
}
