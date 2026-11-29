package com.algorithmic.music.genre;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.arrange.Section.Kind;
import com.algorithmic.music.compose.Key;
import com.algorithmic.music.compose.MotifGenerator;
import com.algorithmic.music.compose.MotifGenerator.MelodyNote;
import com.algorithmic.music.compose.Progression;
import com.algorithmic.music.compose.Scale;
import com.algorithmic.music.compose.StepPattern;
import com.algorithmic.music.render.Score;

import java.util.List;
import java.util.SplittableRandom;

import static com.algorithmic.music.arrange.Part.*;
import static com.algorithmic.music.genre.TechnoGenre.concat;

/**
 * Hard trance, 148 BPM, F# minor (11A). Pounding kick, off-beat bass that jumps an octave on
 * every other hit, a driving 16th lead riff on F#m–D–E–F#m (one chord per bar), off-beat
 * supersaw stabs, fast arps and a breakdown with a 16-bar build.
 */
public final class HardTranceGenre extends BaseGenre {

    // Natural minor: the E major chord (VII) needs E natural, not the harmonic minor's E#.
    private static final Key KEY = Key.of("F#", Scale.NATURAL_MINOR);
    private static final List<List<Integer>> RIFF_CORPUS = List.of(
        List.of(0, 4, 7, 4, 0, 4, 6, 4, 5, 4, 2, 4, 0, 2, 4, 7),
        List.of(7, 4, 2, 4, 7, 6, 4, 2, 0, 2, 4, 2, 6, 4, 2, 0),
        List.of(0, 0, 7, 0, 6, 0, 4, 0, 5, 0, 4, 0, 2, 0, 4, 6)
    );
    private static final String[] RIFF_RHYTHMS = {
        "xxXx xxXx xxXx xxXx",
        "x.xx x.xx x.xx x.Xx",
        "X.x. x.xX .x.x X.x."
    };

    @Override public String id() { return "hard-trance"; }
    @Override public String displayName() { return "Hard Trance"; }
    @Override public double bpm() { return 148; }
    @Override protected Key key() { return KEY; }

    @Override
    protected Arrangement arrangement() {
        Part[] drums = {KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM, CRASH};
        return new Arrangement(List.of(
            Section.of("Intro", Kind.INTRO, 16, 0.65, KICK, CLOSED_HAT, PERC),
            Section.of("Intro 2", Kind.INTRO, 16, 0.75, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM),
            Section.of("Groove", Kind.GROOVE, 16, 0.82, concat(drums, BASS, ARP)),
            Section.of("Build", Kind.BUILD, 16, 0.9, concat(drums, BASS, ARP, LEAD, RISER)).withBuild(8),
            Section.of("Drop", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, LEAD, CHORDS)),
            Section.of("Breakdown", Kind.BREAKDOWN, 32, 0.65, PAD, LEAD, ARP, SNARE, RISER, CRASH).withBuild(16),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, LEAD, CHORDS, ARP)),
            Section.of("Outro", Kind.OUTRO, 16, 0.8, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.65, KICK, CLOSED_HAT, PERC)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            127,
            StepPattern.parse("xxXx xxXx xxXx xxXx"), 72,
            StepPattern.parse("..X. ..X. ..X. ..X."), 100,
            StepPattern.parse(".... X... .... X..."), 116,
            StepPattern.parse("...x ..x. ...x .xx."), 80,
            StepPattern.parse("oxox oxox oxox oxox"), 56,   // unused: no shaker in hard trance
            StepPattern.parse("x.x. x.x. x.x. x.x."), 80
        );
    }

    @Override
    protected void composeParts(Score s) {
        Progression prog = new Progression(KEY, 1, 0, 5, 6, 0);      // F#m  D  E  F#m, one bar each
        SplittableRandom rng = s.random("riff");
        MotifGenerator gen = new MotifGenerator(RIFF_CORPUS, -2, 9);
        StepPattern rhythm = StepPattern.parse(RIFF_RHYTHMS[rng.nextInt(RIFF_RHYTHMS.length)]);
        List<MelodyNote> riff = gen.phrase(prog, 0, rhythm, 1, rng);
        // Breakdown version: same melody, held notes, half the density.
        List<MelodyNote> slow = gen.phrase(prog, 0, StepPattern.parse("x___ ..x_ x___ x___"), 0, s.random("slow"));
        int[] arpOrder = {0, 1, 2, 1, 3, 2, 1, 2, 0, 1, 2, 1, 4, 3, 2, 1};

        StepPattern offbeat = StepPattern.parse("..x. ..x. ..x. ..x.");
        StepPattern octaves = StepPattern.parse(".... ..x. .... ..x.");
        StepPattern stabs = StepPattern.parse("..x. ..x. ..x. ..x.");
        List<Integer> padVoicing = null;
        List<Integer> stabVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            boolean breakdown = s.section(bar).kind() == Kind.BREAKDOWN;
            if (s.plays(BASS, bar)) bass(s, BASS, bar, prog, offbeat, octaves, 1, 104, 1.6);
            if (s.plays(LEAD, bar)) {
                melody(s, LEAD, bar, breakdown ? slow : riff, 4, breakdown ? 92 : 104);
                automateCutoff(s, LEAD, bar);
            }
            if (s.plays(ARP, bar)) arp(s, ARP, bar, prog, arpOrder, 5, 76, 0.5);
            if (s.plays(CHORDS, bar)) {
                stabVoicing = gatedChords(s, CHORDS, bar, prog, 3, 57, 78, stabs, 96, 1.0, stabVoicing);
            }
            if (s.plays(PAD, bar)) padVoicing = pad(s, PAD, bar, prog, 4, 52, 76, 74, padVoicing);
        }

        s.describe(KICK, "Kick de hard trance: transiente fuerte y cola distorsionada corta, afinado a F#.");
        s.describe(BASS, "Bajo saw distorsionado en contratiempo, con salto de octava; sidechain muy marcado.");
        s.describe(LEAD, "Lead hoover o supersaw agresivo (Serum/Spire), con distorsión; CC 74 al cutoff.");
        s.describe(CHORDS, "Stabs supersaw en contratiempo, reverb corta para que no ensucien.");
        s.describe(ARP, "Arp rápido y brillante, una octava arriba.");
        s.describe(PAD, "Pad épico para el breakdown.");
        s.productionNote("Progresión F#m – D – E – F#m (i–VI–VII–i), un compás por acorde: cambia rápido para mantener la energía.");
        s.productionNote("El breakdown usa una versión lenta del riff; el roll de 16 compases sube hasta el drop 2.");
    }
}
