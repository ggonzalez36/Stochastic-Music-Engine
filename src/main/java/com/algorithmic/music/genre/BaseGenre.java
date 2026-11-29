package com.algorithmic.music.genre;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.compose.Key;
import com.algorithmic.music.compose.MotifGenerator.MelodyNote;
import com.algorithmic.music.compose.Progression;
import com.algorithmic.music.compose.StepPattern;
import com.algorithmic.music.render.Score;
import com.algorithmic.music.render.Song;

import java.util.List;
import java.util.SplittableRandom;

/**
 * Common skeleton of the genre composers: a shared drum section, filter automation and the
 * building blocks for bass, chords, arps and melodies. Each genre supplies its arrangement, key,
 * patterns and the pitched parts.
 */
abstract class BaseGenre implements GenreProfile {

    /** Drum programming of a genre: one step pattern and base velocity per drum part. */
    record DrumSpec(
        int kickVelocity,
        StepPattern closedHat, int closedHatVelocity,
        StepPattern openHat, int openHatVelocity,
        StepPattern clap, int clapVelocity,
        StepPattern perc, int percVelocity,
        StepPattern shaker, int shakerVelocity,
        StepPattern ride, int rideVelocity
    ) {}

    protected abstract Arrangement arrangement();

    protected abstract Key key();

    protected abstract DrumSpec drums();

    /** Writes every pitched part (and any genre-specific drum extras) into the score. */
    protected abstract void composeParts(Score score);

    protected String workingTitle(long seed) {
        return displayName() + " (working title, seed " + seed + ")";
    }

    @Override
    public final Song compose(long seed) {
        Score score = new Score(arrangement(), key(), bpm(), seed);
        writeDrums(score, drums());
        composeParts(score);
        return score.toSong(id(), displayName(), workingTitle(seed));
    }

    // ------------------------------------------------------------------ drums

    private void writeDrums(Score s, DrumSpec d) {
        SplittableRandom hatRng = s.random("hats");
        SplittableRandom percRng = s.random("perc");
        SplittableRandom fillRng = s.random("fills");
        for (int bar = 0; bar < s.totalBars(); bar++) {
            Section section = s.section(bar);
            if (s.plays(Part.KICK, bar)) Drums.fourOnTheFloor(s, bar, Drums.energy(s, bar, d.kickVelocity()));
            if (s.plays(Part.CLOSED_HAT, bar)) Drums.play(s, Part.CLOSED_HAT, bar, d.closedHat(), d.closedHatVelocity(), hatRng, 6, 2);
            if (s.plays(Part.OPEN_HAT, bar)) Drums.play(s, Part.OPEN_HAT, bar, d.openHat(), d.openHatVelocity(), hatRng, 4, 1);
            if (s.plays(Part.CLAP, bar)) Drums.play(s, Part.CLAP, bar, d.clap(), d.clapVelocity(), percRng, 3, 0);
            if (s.plays(Part.PERC, bar)) Drums.play(s, Part.PERC, bar, d.perc(), d.percVelocity(), percRng, 8, 2);
            if (s.plays(Part.SHAKER, bar)) Drums.play(s, Part.SHAKER, bar, d.shaker(), d.shakerVelocity(), hatRng, 8, 2);
            if (s.plays(Part.RIDE, bar)) Drums.play(s, Part.RIDE, bar, d.ride(), d.rideVelocity(), hatRng, 5, 1);

            boolean building = s.inBuild(bar);
            if (s.plays(Part.SNARE, bar) && building) Drums.snareRoll(s, bar, 45, 122);
            if (s.plays(Part.RISER, bar) && building && s.barsToSectionEnd(bar) == section.buildBars() - 1) {
                Drums.riser(s, bar, section.buildBars());
            }
            boolean fillHere = Drums.phraseEnd(s, bar) && !building
                && (s.plays(Part.SNARE, bar) || s.plays(Part.TOM, bar))
                && (s.barsToSectionEnd(bar) == 0 || s.barInSection(bar) % 16 == 15);
            if (fillHere) Drums.fill(s, bar, fillRng, 112);

            if (s.plays(Part.CRASH, bar)) {
                boolean start = s.sectionStart(bar) && section.kind() != Section.Kind.INTRO && section.kind() != Section.Kind.OUTRO;
                boolean midDrop = section.kind() == Section.Kind.DROP && s.barInSection(bar) % 16 == 0 && !s.sectionStart(bar);
                if (start) Drums.crash(s, bar, 118);
                else if (midDrop) Drums.crash(s, bar, 96);
            }
        }
    }

    // ------------------------------------------------------------------ automation

    /**
     * Filter opening 0..1 at the start and end of a bar, following the arrangement: closed and
     * slowly opening in grooves, sweeping open through builds, wide open (with a slow wobble) in
     * drops, and dark but rising in breakdowns.
     */
    protected static double[] cutoff(Score s, int bar) {
        Section section = s.section(bar);
        int inSection = s.barInSection(bar);
        double a = inSection / (double) section.bars();
        double b = (inSection + 1) / (double) section.bars();
        return switch (section.kind()) {
            case INTRO, OUTRO -> new double[]{0.35, 0.35};
            case GROOVE -> new double[]{0.30 + 0.25 * a, 0.30 + 0.25 * b};
            case BUILD -> new double[]{0.45 + 0.50 * a, 0.45 + 0.50 * b};
            case DROP -> {
                double wobble = 0.06 * Math.sin(2 * Math.PI * inSection / 16.0);
                double wobbleNext = 0.06 * Math.sin(2 * Math.PI * (inSection + 1) / 16.0);
                yield new double[]{0.88 + wobble, 0.88 + wobbleNext};
            }
            case BREAKDOWN -> new double[]{0.30 + 0.55 * a, 0.30 + 0.55 * b};
        };
    }

    /** Writes CC 74 for one bar as eight points ramping between the two cutoff values. */
    protected static void automateCutoff(Score s, Part part, int bar) {
        double[] range = cutoff(s, bar);
        for (int i = 0; i < 8; i++) {
            double value = range[0] + (range[1] - range[0]) * i / 8.0;
            s.control(part, Score.tick(bar, i * 2), 74, (int) Math.round(127 * Math.clamp(value, 0.0, 1.0)));
        }
    }

    // ------------------------------------------------------------------ pitched building blocks

    protected static int energyVelocity(Score s, int bar, int base) {
        return Drums.energy(s, bar, base);
    }

    /**
     * Bassline: the chord root of the bar on each hit of the pattern.
     *
     * @param octave       Octave of the tonic for the bass register.
     * @param octaveJumps  Optional pattern of steps played an octave higher (null for none).
     * @param lengthSteps  Note length in 16ths.
     */
    protected static void bass(Score s, Part part, int bar, Progression prog, StepPattern pattern,
                               StepPattern octaveJumps, int octave, int velocity, double lengthSteps) {
        int root = prog.rootAt(bar);
        int base = energyVelocity(s, bar, velocity);
        List<StepPattern.Hit> jumps = octaveJumps == null ? List.of() : octaveJumps.hitsInBar(bar);
        for (StepPattern.Hit hit : pattern.hitsInBar(bar)) {
            boolean up = jumps.stream().anyMatch(j -> j.step() == hit.step());
            int pitch = s.key().midi(root + (up ? 7 : 0), octave);
            s.note(part, bar, hit.step(), hit.length() > 1 ? hit.length() : lengthSteps, pitch, hit.level().velocity(base));
        }
    }

    /**
     * Sustained chords, voice-led, one voicing per chord change. Returns the last voicing so the
     * caller can carry it into the next bar.
     */
    protected static List<Integer> pad(Score s, Part part, int bar, Progression prog, int voices,
                                       int low, int high, int velocity, List<Integer> previous) {
        int perChord = prog.barsPerChord();
        if (bar % perChord != 0 && !s.sectionStart(bar)) return previous;
        int barsLeftInChord = perChord - bar % perChord;
        int bars = Math.min(barsLeftInChord, s.barsToSectionEnd(bar) + 1);
        List<Integer> voicing = prog.voicing(bar, voices, low, high, previous);
        int v = energyVelocity(s, bar, velocity);
        for (int pitch : voicing) {
            s.note(part, bar, 0, bars * 16 - 0.5, pitch, v);
        }
        return voicing;
    }

    /** Gated chords (trance gate / techno stabs): the voiced chord on each hit of the pattern. */
    protected static List<Integer> gatedChords(Score s, Part part, int bar, Progression prog, int voices,
                                               int low, int high, StepPattern pattern, int velocity,
                                               double gate, List<Integer> previous) {
        List<Integer> voicing = prog.voicing(bar, voices, low, high, previous);
        int base = energyVelocity(s, bar, velocity);
        for (StepPattern.Hit hit : pattern.hitsInBar(bar)) {
            double length = hit.length() > 1 ? hit.length() * gate : gate;
            for (int pitch : voicing) s.note(part, bar, hit.step(), length, pitch, hit.level().velocity(base));
        }
        return voicing;
    }

    /**
     * 16th-note arpeggio over the chord of the bar.
     *
     * @param order Indices into the chord tones (low to high, chord tones spread over two octaves),
     *              one per 16th; -1 rests.
     */
    protected static void arp(Score s, Part part, int bar, Progression prog, int[] order, int baseOctave,
                              int velocity, double gate) {
        int[] degrees = prog.chordDegrees(bar, 3);
        int base = energyVelocity(s, bar, velocity);
        for (int step = 0; step < 16; step++) {
            int index = order[step % order.length];
            if (index < 0) continue;
            int degree = degrees[index % 3] + 7 * (index / 3);
            int accent = step % 4 == 0 ? 8 : step % 2 == 0 ? 0 : -8;
            s.note(part, bar, step, gate, s.key().midi(degree, baseOctave), base + accent);
        }
    }

    /**
     * Places an 8-bar melodic phrase, bar {@code bar % 8} of it, at the given octave.
     */
    protected static void melody(Score s, Part part, int bar, List<MelodyNote> phrase, int octave, int velocity) {
        int phraseBar = Math.floorMod(bar, 8);
        int base = energyVelocity(s, bar, velocity);
        for (MelodyNote n : phrase) {
            if (n.bar() != phraseBar) continue;
            int pitch = s.key().midi(n.degree(), octave);
            s.note(part, bar, n.step(), n.length(), pitch, n.accent() ? Math.min(127, base + 14) : base);
        }
    }
}
