package com.algorithmic.music.audio;

import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.render.PartTrack;
import com.algorithmic.music.render.Song;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Renders a {@link Song} to a mixed and mastered stereo WAV with the built-in synthesisers: a
 * 909-style drum machine tuned to the key, subtractive bass and sub rumble, a monophonic 303,
 * detuned leads, plucks, pads and supersaws, sidechain to the kick, reverb and delay sends, and
 * a master chain (mono low end, saturation, look-ahead limiter at -1 dBFS).
 *
 * <p>It is a faithful sketch of the track's sound and energy, made to judge and compare renders.
 * A release still benefits from real instruments and a proper master in a DAW.
 */
public final class StudioRenderer {

    /** Loudness target of the loudest 8-bar stretch (RMS, roughly the integrated LUFS of club masters). */
    private static final double TARGET_RMS_DB = -9.5;
    private static final double CEILING_DB = -1.0;
    private static final double TAIL_SECONDS = 4.0;

    /** Mixer strip of a part: level (dB), pan, reverb send, delay send, sidechain depth 0..1. */
    private record Strip(double gainDb, double pan, double reverb, double delay, double sidechain) {}

    private static final Map<Part, Strip> STRIPS = Map.ofEntries(
        Map.entry(Part.KICK, new Strip(0, 0, 0, 0, 0)),
        Map.entry(Part.CLAP, new Strip(1, 0.05, 0.35, 0, 0)),
        Map.entry(Part.SNARE, new Strip(-11, -0.05, 0.35, 0.05, 0)),
        Map.entry(Part.CLOSED_HAT, new Strip(-6, 0.18, 0.04, 0, 0.15)),
        Map.entry(Part.OPEN_HAT, new Strip(-7, -0.12, 0.08, 0, 0.2)),
        Map.entry(Part.RIDE, new Strip(-11, -0.25, 0.15, 0, 0.1)),
        Map.entry(Part.PERC, new Strip(-11, -0.35, 0.2, 0.25, 0.1)),
        Map.entry(Part.SHAKER, new Strip(-21, 0.4, 0.1, 0, 0.1)),
        Map.entry(Part.TOM, new Strip(-11, 0.2, 0.3, 0, 0)),
        Map.entry(Part.CRASH, new Strip(-15, 0, 0.45, 0, 0)),
        // Rumble sits well under the kick: loud enough to fill the gaps, never to mask the punch.
        Map.entry(Part.RUMBLE, new Strip(-15, 0, 0.15, 0, 0.95)),
        Map.entry(Part.BASS, new Strip(-6, 0, 0, 0, 0.85)),
        Map.entry(Part.ACID, new Strip(-7, 0, 0.12, 0.22, 0.35)),
        Map.entry(Part.LEAD, new Strip(-10, 0, 0.3, 0.3, 0.35)),
        Map.entry(Part.ARP, new Strip(-13, 0, 0.3, 0.35, 0.45)),
        Map.entry(Part.PAD, new Strip(-14, 0, 0.55, 0.05, 0.6)),
        Map.entry(Part.CHORDS, new Strip(-11, 0, 0.35, 0.12, 0.6)),
        Map.entry(Part.RISER, new Strip(-15, 0, 0.45, 0.1, 0))
    );

    /**
     * Genre-specific level trims (dB): in techno the riff sits under the groove and the rumble
     * stays well below the kick; in trance the lead and supersaws are the stars.
     */
    private static final Map<String, Map<Part, Double>> GENRE_TRIMS = Map.of(
        "techno", Map.of(Part.LEAD, -7.0, Part.RUMBLE, -2.0, Part.CHORDS, -2.0),
        "acid-techno", Map.of(Part.BASS, -3.0),
        "melodic-techno", Map.of(Part.LEAD, -2.0),
        "trance", Map.of(Part.LEAD, 2.0, Part.CHORDS, 1.0),
        "hard-trance", Map.of(Part.LEAD, -1.0)
    );

    private StudioRenderer() {}

    public static void renderWav(Song song, File out) throws IOException {
        Timeline time = new Timeline(song.bpm(), song.ppq());
        int frames = (int) ((song.durationSeconds() + TAIL_SECONDS) * Dsp.SAMPLE_RATE);
        Mix mix = new Mix(frames);
        double beat = 60.0 / song.bpm();

        PartTrack kickTrack = song.tracks().get(Part.KICK);
        if (kickTrack != null) {
            double[] kicks = kickTrack.notes().stream().mapToDouble(n -> time.seconds(n.start())).toArray();
            mix.buildSidechain(kicks, beat * 0.22);
        }

        DrumSynth drums = new DrumSynth(song.seed());
        DrumSynth.KickVoice kick = DrumSynth.kickFor(song.genreId(), song.key().tonicPitchClass());
        SynthVoices synths = new SynthVoices(song.seed(), SynthVoices.toneFor(song.genreId()));
        AcidVoice acid = new AcidVoice();

        // Drums are pre-rendered one-shots and cheap: render them here. Synth parts are spread over
        // worker threads, each with its own buses, and summed in a fixed order (deterministic).
        List<Part> synthParts = new ArrayList<>();
        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            Part part = e.getKey();
            if (part.isDrum()) {
                timed(part, () -> drums.render(part, e.getValue().notes(), time, channel(mix, part, song.genreId()), kick));
            } else {
                synthParts.add(part);
            }
        }
        List<List<Part>> plan = balance(synthParts, song, time);
        List<Mix> workers = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, plan.size()))) {
            List<Future<Mix>> futures = new ArrayList<>();
            for (List<Part> parts : plan) {
                futures.add(pool.submit(() -> {
                    Mix own = mix.worker();
                    for (Part part : parts) {
                        PartTrack track = song.tracks().get(part);
                        Mix.Channel ch = channel(own, part, song.genreId());
                        timed(part, () -> {
                            if (part == Part.ACID) acid.render(track.notes(), track.controls(), time, ch);
                            else synths.render(part, track.notes(), track.controls(), time, ch);
                        });
                    }
                    return own;
                }));
            }
            for (Future<Mix> f : futures) workers.add(f.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Render interrupted", e);
        } catch (ExecutionException e) {
            throw new IOException("Render failed: " + e.getCause(), e.getCause());
        }
        for (Mix w : workers) mix.addAll(w);
        workers.clear();
        long fx = System.nanoTime();

        CompletableFuture<float[][]> delay = CompletableFuture.supplyAsync(
            () -> Effects.pingPong(mix.delaySend, beat * 0.75, 0.38, 0.9));
        float[][] reverb = Effects.reverb(mix.reverbSend, 0.86, 0.25, 1.0);
        float[][] echoes = delay.join();
        for (int i = 0; i < frames; i++) {
            mix.left[i] += reverb[0][i] + echoes[0][i];
            mix.right[i] += reverb[1][i] + echoes[1][i];
        }
        Effects.monoLowEnd(mix.left, mix.right, 150);
        if (Boolean.getBoolean("studio.raw")) {
            // Diagnostic: unmastered mix at fixed gain, for comparing the level of individual parts.
            write(mix.left, mix.right, out, song.seed());
            return;
        }
        double gainDb = TARGET_RMS_DB - Effects.loudestRmsDb(mix.left, mix.right, beat * 32);
        Effects.master(mix.left, mix.right, gainDb, 1.15, CEILING_DB);
        if (Boolean.getBoolean("studio.debug")) System.out.printf("  effects+master %6.2f s%n", (System.nanoTime() - fx) / 1e9);
        write(mix.left, mix.right, out, song.seed());
    }

    private static final int WORKERS = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 3);

    private static Mix.Channel channel(Mix mix, Part part, String genreId) {
        Strip s = STRIPS.get(part);
        double trim = GENRE_TRIMS.getOrDefault(genreId, Map.of()).getOrDefault(part, 0.0);
        return mix.channel(s.gainDb() + trim, s.pan(), s.reverb(), s.delay(), s.sidechain());
    }

    /** Splits synth parts over the workers by estimated cost (sounding time x voices), largest first. */
    private static List<List<Part>> balance(List<Part> parts, Song song, Timeline time) {
        int workers = Math.max(1, Math.min(WORKERS, parts.size()));
        List<List<Part>> plan = new ArrayList<>();
        double[] load = new double[workers];
        for (int i = 0; i < workers; i++) plan.add(new ArrayList<>());
        List<Part> sorted = new ArrayList<>(parts);
        sorted.sort((a, b) -> Double.compare(cost(b, song, time), cost(a, song, time)));
        for (Part p : sorted) {
            int best = 0;
            for (int i = 1; i < workers; i++) if (load[i] < load[best]) best = i;
            plan.get(best).add(p);
            load[best] += cost(p, song, time);
        }
        plan.removeIf(List::isEmpty);
        return plan;
    }

    private static double cost(Part part, Song song, Timeline time) {
        double voices = switch (part) {
            case CHORDS -> 7;
            case PAD -> 5;
            case LEAD -> 3;
            default -> 1.5;
        };
        double seconds = song.tracks().get(part).notes().stream().mapToDouble(n -> time.seconds(n.length()) + 0.3).sum();
        return seconds * voices;
    }

    private static void timed(Part part, Runnable work) {
        long t0 = System.nanoTime();
        work.run();
        if (Boolean.getBoolean("studio.debug")) {
            System.out.printf("  %-10s %6.2f s%n", part, (System.nanoTime() - t0) / 1e9);
        }
    }

    /** 16-bit stereo WAV with TPDF dither (seeded, so the file is reproducible). */
    private static void write(float[] left, float[] right, File out, long seed) throws IOException {
        File parent = out.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
        byte[] bytes = new byte[left.length * 4];
        Dsp.Noise dither = new Dsp.Noise(seed + 99);
        for (int i = 0; i < left.length; i++) {
            int l = toPcm(left[i], dither);
            int r = toPcm(right[i], dither);
            bytes[i * 4] = (byte) l;
            bytes[i * 4 + 1] = (byte) (l >> 8);
            bytes[i * 4 + 2] = (byte) r;
            bytes[i * 4 + 3] = (byte) (r >> 8);
        }
        AudioFormat format = new AudioFormat(Dsp.SAMPLE_RATE, 16, 2, true, false);
        try (AudioInputStream stream = new AudioInputStream(new ByteArrayInputStream(bytes), format, left.length)) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, out);
        }
    }

    private static int toPcm(double sample, Dsp.Noise dither) {
        double tpdf = (dither.next() + dither.next()) * 0.5 / 32768.0;
        return Math.clamp(Math.round((sample + tpdf) * 32767.0), -32768, 32767);
    }
}
