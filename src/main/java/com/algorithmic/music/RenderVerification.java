package com.algorithmic.music;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.genre.GenreProfile;
import com.algorithmic.music.genre.Genres;
import com.algorithmic.music.render.MidiExporter;
import com.algorithmic.music.render.PartTrack;
import com.algorithmic.music.render.Score;
import com.algorithmic.music.render.Song;

import javax.sound.midi.MetaMessage;
import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.midi.Track;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Checks every genre over several seeds against the rules a releasable, DJ-mixable track must
 * follow. Like {@link VerificationTest}, a main-based program: it throws on the first failure.
 *
 * <pre>java -cp bin com.algorithmic.music.RenderVerification</pre>
 */
public final class RenderVerification {

    private static final int SEEDS = 5;

    public static void main(String[] args) throws Exception {
        System.out.println(">>> RUNNING RENDER VERIFICATION (" + Genres.all().size() + " genres x " + SEEDS + " seeds)\n");
        for (GenreProfile genre : Genres.all()) {
            byte[] previous = null;
            for (long seed = 1; seed <= SEEDS; seed++) {
                Song song = genre.compose(seed);
                checkStructure(song);
                checkDjZones(song);
                checkNotes(song);
                checkKick(song);
                checkConsonance(song);
                byte[] midi = midiBytes(song);
                check(Arrays.equals(midi, midiBytes(genre.compose(seed))), song, "same seed must render identical MIDI");
                if (previous != null) check(!Arrays.equals(midi, previous), song, "different seeds must give different tracks");
                previous = midi;
                checkRoundTrip(song, midi);
            }
            System.out.printf("[PASS] %-15s %d seeds: structure, DJ zones, key, consonance, ranges, kick, determinism, MIDI round trip%n",
                genre.displayName(), SEEDS);
        }
        if (Arrays.asList(args).contains("--audio")) {
            System.out.println();
            for (GenreProfile genre : Genres.all()) checkAudio(genre.compose(1));
        } else {
            System.out.println("\n(add --audio to also render and check the studio preview of every genre, ~2 min)");
        }
        System.out.println("\n>>> ALL RENDER CHECKS PASSED");
    }

    /**
     * Studio preview: no clipping or invalid samples, peak at the limiter ceiling, loudness near
     * the target in the loudest section, a quiet breakdown, and byte-identical output on re-render.
     */
    private static void checkAudio(Song song) throws Exception {
        java.io.File a = java.io.File.createTempFile("verify-a", ".wav");
        java.io.File b = java.io.File.createTempFile("verify-b", ".wav");
        try {
            com.algorithmic.music.audio.StudioRenderer.renderWav(song, a);
            com.algorithmic.music.audio.StudioRenderer.renderWav(song, b);
            byte[] bytes = java.nio.file.Files.readAllBytes(a.toPath());
            check(Arrays.equals(bytes, java.nio.file.Files.readAllBytes(b.toPath())), song, "same song must render the same WAV");
            int header = 44;
            int frames = (bytes.length - header) / 4;
            double framesPerBar = 44_100 * 4 * 60.0 / song.bpm();
            int peak = 0;
            double loudest = -200;
            double breakdown = 0;
            Arrangement arrangement = song.arrangement();
            for (int s = 0; s < arrangement.sections().size(); s++) {
                int from = (int) (arrangement.startBar(s) * framesPerBar);
                int to = (int) Math.min(frames, (arrangement.startBar(s) + arrangement.sections().get(s).bars()) * framesPerBar);
                double sum = 0;
                for (int f = from; f < to; f++) {
                    for (int c = 0; c < 2; c++) {
                        int i = header + f * 4 + c * 2;
                        int v = (short) ((bytes[i + 1] << 8) | (bytes[i] & 0xFF));
                        peak = Math.max(peak, Math.abs(v));
                        sum += (double) v * v;
                    }
                }
                double db = 10 * Math.log10(sum / (2.0 * Math.max(1, to - from)) / (32768.0 * 32768.0) + 1e-12);
                loudest = Math.max(loudest, db);
                if (arrangement.sections().get(s).kind() == Section.Kind.BREAKDOWN) breakdown = db;
            }
            double peakDb = 20 * Math.log10(peak / 32768.0);
            check(peak < 32767, song, "preview clips");
            check(peakDb <= -0.9 && peakDb >= -3, song, "peak " + peakDb + " dBFS is not at the -1 dBFS ceiling");
            check(loudest >= -13 && loudest <= -8, song, "loudest section at " + loudest + " dB RMS, expected about -9.5");
            check(breakdown < loudest - 3, song, "breakdown should be clearly quieter than the drops");
            System.out.printf("[PASS] %-15s preview: peak %.1f dBFS, loudest section %.1f dB RMS, breakdown %.1f dB, deterministic%n",
                song.genreName(), peakDb, loudest, breakdown);
        } finally {
            a.delete();
            b.delete();
        }
    }

    private static void checkStructure(Song song) {
        Arrangement a = song.arrangement();
        for (Section s : a.sections()) check(s.bars() % 8 == 0, song, "section " + s.name() + " is not a multiple of 8 bars");
        double minutes = song.durationSeconds() / 60;
        check(minutes >= 4.5 && minutes <= 8, song, "length " + minutes + " min is outside 4.5..8 min");
        check(a.sections().stream().filter(s -> s.kind() == Section.Kind.DROP).count() >= 2, song, "needs two drops");
        check(a.sections().stream().anyMatch(s -> s.kind() == Section.Kind.BREAKDOWN), song, "needs a breakdown");
    }

    /** First and last 32 bars: only drum tracks may sound. */
    private static void checkDjZones(Song song) {
        long zone = Arrangement.DJ_ZONE_BARS * song.ticksPerBar();
        long end = song.totalTicks();
        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            if (e.getKey().isDrum()) continue;
            for (PartTrack.Note n : e.getValue().notes()) {
                check(n.start() >= zone && n.end() <= end - zone, song,
                    e.getKey() + " note at tick " + n.start() + " sounds inside a drums-only DJ zone");
            }
        }
    }

    private static void checkNotes(Song song) {
        long end = song.totalTicks();
        for (Map.Entry<Part, PartTrack> e : song.tracks().entrySet()) {
            Part part = e.getKey();
            List<PartTrack.Note> notes = e.getValue().notes();
            long[] lastEndByPitch = new long[128];
            Arrays.fill(lastEndByPitch, -1);
            PartTrack.Note previousMono = null;
            for (PartTrack.Note n : notes) {
                check(n.end() <= end, song, part + " note runs past the end of the track");
                check(n.start() >= lastEndByPitch[n.pitch()], song, part + " has overlapping notes on pitch " + n.pitch());
                lastEndByPitch[n.pitch()] = n.end();
                if (part.isDrum()) {
                    check(n.pitch() == part.drumNote(), song, part + " uses the wrong drum note " + n.pitch());
                    continue;
                }
                check(song.key().contains(n.pitch()), song, part + " note " + n.pitch() + " is outside " + song.key().displayName());
                switch (part) {
                    case BASS, RUMBLE -> {
                        check(n.pitch() <= 52, song, part + " note " + n.pitch() + " is too high for a bass");
                        if (previousMono != null) {
                            check(n.start() >= previousMono.end(), song, part + " must be monophonic (overlap at tick " + n.start() + ")");
                        }
                        previousMono = n;
                    }
                    case LEAD, ARP, CHORDS, PAD -> check(n.pitch() >= 48, song, part + " note " + n.pitch() + " is too low (muddy)");
                    default -> { }
                }
            }
        }
    }

    /** Every bar of a section with a kick has four kicks, or three on the pull-back bar before a drop. */
    private static void checkKick(Song song) {
        PartTrack kick = song.tracks().get(Part.KICK);
        check(kick != null, song, "no kick track");
        int[] perBar = new int[song.arrangement().totalBars()];
        for (PartTrack.Note n : kick.notes()) perBar[(int) (n.start() / song.ticksPerBar())]++;
        Arrangement a = song.arrangement();
        for (int bar = 0; bar < perBar.length; bar++) {
            Section s = a.sectionAt(bar);
            if (!s.has(Part.KICK)) {
                check(perBar[bar] == 0, song, "kick in bar " + (bar + 1) + " of " + s.name());
                continue;
            }
            int index = a.indexAt(bar);
            boolean lastBar = bar == a.startBar(index) + s.bars() - 1;
            boolean beforeDrop = lastBar && index + 1 < a.sections().size()
                && a.sections().get(index + 1).kind() == Section.Kind.DROP;
            check(perBar[bar] == (beforeDrop ? 3 : 4), song, "bar " + (bar + 1) + " has " + perBar[bar] + " kicks");
        }
    }

    /**
     * Hooks must agree with the bass: on beats 1–4, every lead, arp, acid and chord note must form
     * a consonant interval (unison/octave, third, fifth, sixth or minor seventh) with the bass note
     * sounding there. Pads are exempt: their major sevenths are intended colour.
     */
    private static void checkConsonance(Song song) {
        PartTrack bass = song.tracks().containsKey(Part.BASS) ? song.tracks().get(Part.BASS) : song.tracks().get(Part.RUMBLE);
        if (bass == null) return;
        List<PartTrack.Note> bassNotes = bass.notes();
        long beat = Score.PPQ;
        for (Part part : List.of(Part.LEAD, Part.ARP, Part.ACID, Part.CHORDS)) {
            PartTrack track = song.tracks().get(part);
            if (track == null) continue;
            for (PartTrack.Note n : track.notes()) {
                if (n.start() % beat != 0) continue;
                Integer root = bassAround(bassNotes, n.start(), beat);
                if (root == null) continue;
                int interval = Math.floorMod(n.pitch() - root, 12);
                boolean consonant = interval == 0 || interval == 3 || interval == 4 || interval == 7
                    || interval == 8 || interval == 9 || interval == 10;
                check(consonant, song, part + " note " + n.pitch() + " at bar " + (n.start() / song.ticksPerBar() + 1)
                    + " clashes with bass " + root + " (interval " + interval + " semitones)");
            }
        }
    }

    /** Pitch of the bass note that starts within the same beat as {@code tick}, or null. */
    private static Integer bassAround(List<PartTrack.Note> bassNotes, long tick, long beat) {
        for (PartTrack.Note b : bassNotes) {
            if (b.start() >= tick + beat) return null;
            if (b.start() >= tick || b.end() > tick) return b.pitch();
        }
        return null;
    }

    private static void checkRoundTrip(Song song, byte[] midi) throws Exception {
        Sequence seq = MidiSystem.getSequence(new ByteArrayInputStream(midi));
        check(seq.getDivisionType() == Sequence.PPQ && seq.getResolution() == Score.PPQ, song, "wrong MIDI resolution");
        check(seq.getTracks().length == song.tracks().size() + 1, song, "wrong number of MIDI tracks");
        check(seq.getTickLength() >= song.totalTicks(), song, "MIDI shorter than the arrangement");
        Track conductor = seq.getTracks()[0];
        boolean tempoOk = false;
        int markers = 0;
        for (int i = 0; i < conductor.size(); i++) {
            MidiEvent ev = conductor.get(i);
            if (ev.getMessage() instanceof MetaMessage m) {
                if (m.getType() == 0x51) {
                    byte[] d = m.getData();
                    int micros = ((d[0] & 0xFF) << 16) | ((d[1] & 0xFF) << 8) | (d[2] & 0xFF);
                    tempoOk = Math.abs(60_000_000.0 / micros - song.bpm()) < 0.01;
                }
                if (m.getType() == 0x06) markers++;
            }
        }
        check(tempoOk, song, "tempo meta event missing or wrong");
        check(markers == song.arrangement().sections().size(), song, "one marker per section expected");
        int noteOns = 0;
        for (int t = 1; t < seq.getTracks().length; t++) {
            Track track = seq.getTracks()[t];
            for (int i = 0; i < track.size(); i++) {
                if (track.get(i).getMessage() instanceof ShortMessage sm
                    && sm.getCommand() == ShortMessage.NOTE_ON && sm.getData2() > 0) noteOns++;
            }
        }
        int expected = song.tracks().values().stream().mapToInt(tr -> tr.notes().size()).sum();
        check(noteOns == expected, song, "MIDI has " + noteOns + " NOTE_ONs, expected " + expected);
    }

    private static byte[] midiBytes(Song song) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MidiSystem.write(MidiExporter.toSequence(song), 1, out);
        return out.toByteArray();
    }

    private static void check(boolean condition, Song song, String message) {
        if (!condition) {
            throw new AssertionError("[" + song.genreName() + " seed " + song.seed() + "] " + message);
        }
    }
}
