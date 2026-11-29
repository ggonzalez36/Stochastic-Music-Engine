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
 * Melodic techno, 124 BPM, D minor (7A). Rolling 16th bass on the chord roots, a filtered
 * 16th arpeggio that opens across the track, warm minor-seventh pads on i–VI–III–VII, and an
 * emotive lead hook exposed in the long breakdown and doubled in the second drop.
 */
public final class MelodicTechnoGenre extends BaseGenre {

    private static final Key KEY = Key.of("D", Scale.NATURAL_MINOR);
    private static final List<List<Integer>> LEAD_CORPUS = List.of(
        List.of(0, 2, 0, 4, 3, 2, 0, -1, 0, 2, 4, 2, 3, 2, 0, 0),
        List.of(4, 5, 4, 2, 0, 2, -1, 0, 4, 2, 3, 4, 2, 1, 0, 0),
        List.of(7, 6, 4, 2, 4, 5, 4, 2, 0, 2, 4, 6, 7, 6, 4, 4)
    );
    private static final String[] LEAD_RHYTHMS = {
        "x__. x_.. x___ ..x. x__. x_.. x___ ....",
        "x_.x _.x_ x___ .... x_.x _.x_ x__. x...",
        "x___ x_x. x___ .x.. x___ x_x. x_._ x..."
    };
    private static final int[][] ARP_ORDERS = {
        {0, 1, 2, 3, 2, 1, 0, 1, 2, 3, 4, 3, 2, 1, 2, 3},
        {0, 2, 1, 3, 2, 4, 3, 5, 0, 2, 1, 3, 2, 4, 3, 1},
        {0, 3, 1, 4, 2, 5, 1, 4, 0, 3, 1, 4, 2, 5, 3, 1}
    };

    @Override public String id() { return "melodic-techno"; }
    @Override public String displayName() { return "Melodic Techno"; }
    @Override public double bpm() { return 124; }
    @Override protected Key key() { return KEY; }

    @Override
    protected Arrangement arrangement() {
        Part[] drums = {KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM, CRASH};
        return new Arrangement(List.of(
            Section.of("Intro", Kind.INTRO, 16, 0.55, KICK, CLOSED_HAT, SHAKER),
            Section.of("Intro 2", Kind.INTRO, 16, 0.65, KICK, CLOSED_HAT, SHAKER, CLAP, PERC, TOM, SNARE),
            Section.of("Groove", Kind.GROOVE, 32, 0.75, concat(drums, BASS, ARP)),
            Section.of("Build", Kind.BUILD, 16, 0.85, concat(drums, BASS, ARP, PAD, RISER)).withBuild(8),
            Section.of("Drop", Kind.DROP, 32, 1.0, concat(drums, BASS, ARP, PAD, CHORDS)),
            Section.of("Breakdown", Kind.BREAKDOWN, 32, 0.6, PAD, LEAD, ARP, SNARE, RISER, CRASH).withBuild(8),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, ARP, PAD, LEAD)),
            Section.of("Outro", Kind.OUTRO, 16, 0.7, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.55, KICK, CLOSED_HAT, SHAKER)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            116,
            StepPattern.parse("..x. ..x. ..x. ..xo"), 74,
            StepPattern.parse("..x. ..x. ..x. ..x."), 80,
            StepPattern.parse(".... x... .... x..."), 100,
            StepPattern.parse("..o. .x.. ..o. x.o."), 72,
            StepPattern.parse("xoxo xoxo xoxo xoxo"), 58,
            StepPattern.parse("x.x. x.x. x.x. x.x."), 62
        );
    }

    @Override
    protected void composeParts(Score s) {
        Progression prog = new Progression(KEY, 2, 0, 5, 2, 6);      // Dm  Bb  F  C
        SplittableRandom rng = s.random("lead");
        MotifGenerator gen = new MotifGenerator(LEAD_CORPUS, -1, 9);
        List<MelodyNote> hook = gen.phrase(prog, 0,
            StepPattern.parse(LEAD_RHYTHMS[rng.nextInt(LEAD_RHYTHMS.length)]), 0, rng);
        int[] arpOrder = ARP_ORDERS[s.random("arp").nextInt(ARP_ORDERS.length)];

        StepPattern bassPattern = StepPattern.parse(".xXx .xXx .xXx .xXx");
        StepPattern chordPattern = StepPattern.parse("..x. .... ..x. ..x.");
        List<Integer> padVoicing = null;
        List<Integer> chordVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            if (s.plays(BASS, bar)) bass(s, BASS, bar, prog, bassPattern, null, 1, 96, 0.9);
            if (s.plays(ARP, bar)) {
                arp(s, ARP, bar, prog, arpOrder, 4, 86, 0.8);
                automateCutoff(s, ARP, bar);
            }
            if (s.plays(PAD, bar)) padVoicing = pad(s, PAD, bar, prog, 4, 50, 74, 72, padVoicing);
            if (s.plays(CHORDS, bar)) {
                chordVoicing = gatedChords(s, CHORDS, bar, prog, 3, 62, 81, chordPattern, 84, 1.5, chordVoicing);
            }
            if (s.plays(LEAD, bar)) {
                boolean breakdown = s.section(bar).kind() == Kind.BREAKDOWN;
                melody(s, LEAD, bar, hook, 4, breakdown ? 92 : 100);
                if (!breakdown) melody(s, LEAD, bar, hook, 5, 70);   // octave double in the last drop
            }
        }

        s.describe(BASS, "Bajo analógico redondo (Moog/Diva), D1–D2, notas cortas; sidechain al kick.");
        s.describe(ARP, "Pluck brillante con filtro; CC 74 abre el filtro a lo largo del track. Delay 1/8 punteado.");
        s.describe(PAD, "Pad cálido con acordes menores de 7ª; reverb larga, recorte de graves en 200 Hz.");
        s.describe(CHORDS, "Stab de acorde suave, con reverb larga; solo en el primer drop.");
        s.describe(LEAD, "Lead emotivo (saw con detune o pluck largo), reverb y delay grandes; en el drop 2 duplicado una octava arriba.");
        s.describe(SHAKER, "Shaker suave en 16avos, panning ligero.");
        s.describe(RISER, "Riser de ruido con reverb; CC 74 al filtro.");
        s.productionNote("El hook del lead aparece primero solo en el breakdown (momento emotivo) y vuelve en el drop 2.");
        s.productionNote("Progresión: Dm – Bb – F – C (i–VI–III–VII), 2 compases por acorde.");
    }
}
