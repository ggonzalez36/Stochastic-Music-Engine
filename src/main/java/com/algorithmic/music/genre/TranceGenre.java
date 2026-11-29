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
 * Uplifting trance, 138 BPM, A minor (8A). The classic recipe: rolling off-beat bass on
 * Am–F–C–G, a pluck arp, supersaw chords through a trance gate in the drops, a 32-bar breakdown
 * that states the anthem lead over pads, then a 16-bar snare-roll build into the final drop.
 */
public final class TranceGenre extends BaseGenre {

    private static final Key KEY = Key.of("A", Scale.NATURAL_MINOR);
    private static final List<List<Integer>> LEAD_CORPUS = List.of(
        List.of(0, 2, 4, 2, 0, -1, 0, 4, 5, 4, 2, 4, 2, 1, 0, -1),
        List.of(0, 2, 4, 7, 6, 4, 5, 4, 2, 0, 1, 2, 4, 2, 1, 0),
        List.of(4, 4, 5, 4, 2, 2, 4, 2, 0, 0, 2, 0, -1, 0, 1, 2),
        List.of(7, 6, 7, 9, 7, 6, 4, 6, 7, 4, 2, 4, 5, 4, 2, 0)
    );
    private static final String[] LEAD_RHYTHMS = {
        "x..x ..x. x..x ..x. x..x ..x. x_.. x...",
        "x.x. x..x .x.. x... x.x. x..x .x.x x___",
        "x__x __x_ x__x __x_ x__x __x_ x_x_ x___"
    };
    private static final int[][] ARP_ORDERS = {
        {0, 1, 2, 3, 0, 1, 2, 3, 0, 1, 2, 3, 0, 1, 2, 3},
        {0, 2, 4, 2, 1, 3, 5, 3, 0, 2, 4, 2, 1, 3, 5, 3},
        {3, 0, 2, 0, 4, 0, 2, 0, 3, 0, 2, 0, 5, 0, 4, 2}
    };

    @Override public String id() { return "trance"; }
    @Override public String displayName() { return "Trance"; }
    @Override public double bpm() { return 138; }
    @Override protected Key key() { return KEY; }

    @Override
    protected Arrangement arrangement() {
        Part[] drums = {KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM, CRASH};
        return new Arrangement(List.of(
            Section.of("Intro", Kind.INTRO, 16, 0.6, KICK, CLOSED_HAT, PERC),
            Section.of("Intro 2", Kind.INTRO, 16, 0.7, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM),
            Section.of("Groove", Kind.GROOVE, 32, 0.8, concat(drums, BASS, ARP)),
            Section.of("Build", Kind.BUILD, 16, 0.88, concat(drums, BASS, ARP, PAD, RISER)).withBuild(8),
            Section.of("Drop", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, ARP, CHORDS)),
            Section.of("Breakdown", Kind.BREAKDOWN, 32, 0.62, PAD, LEAD, ARP, SNARE, RISER, CRASH).withBuild(16),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, ARP, CHORDS, LEAD)),
            Section.of("Outro", Kind.OUTRO, 16, 0.75, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.6, KICK, CLOSED_HAT, PERC)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            120,
            StepPattern.parse("x.x. x.x. x.x. x.xo"), 70,
            StepPattern.parse("..X. ..X. ..X. ..X."), 96,
            StepPattern.parse(".... x... .... x..."), 108,
            StepPattern.parse(".... ...x .... .x.."), 74,
            StepPattern.parse("oxox oxox oxox oxox"), 56,
            StepPattern.parse("..x. ..x. ..x. ..x."), 74
        );
    }

    @Override
    protected void composeParts(Score s) {
        Progression prog = new Progression(KEY, 2, 0, 5, 2, 6);      // Am  F  C  G
        SplittableRandom rng = s.random("lead");
        MotifGenerator gen = new MotifGenerator(LEAD_CORPUS, 0, 11);
        List<MelodyNote> anthem = gen.phrase(prog, 0,
            StepPattern.parse(LEAD_RHYTHMS[rng.nextInt(LEAD_RHYTHMS.length)]), 0, rng);
        int[] arpOrder = ARP_ORDERS[s.random("arp").nextInt(ARP_ORDERS.length)];

        StepPattern rolling = StepPattern.parse(".xxx .xxx .xxx .xxx");
        StepPattern gate = StepPattern.parse("xx.x x.xx .xx. x.xx");
        List<Integer> padVoicing = null;
        List<Integer> gateVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            if (s.plays(BASS, bar)) bass(s, BASS, bar, prog, rolling, null, 1, 98, 0.85);
            if (s.plays(ARP, bar)) {
                arp(s, ARP, bar, prog, arpOrder, 4, 84, 0.6);
                automateCutoff(s, ARP, bar);
            }
            if (s.plays(PAD, bar)) padVoicing = pad(s, PAD, bar, prog, 4, 52, 76, 76, padVoicing);
            if (s.plays(CHORDS, bar)) {
                // Triads: the classic supersaw gate sound (sevenths would blur at this speed).
                gateVoicing = gatedChords(s, CHORDS, bar, prog, 3, 57, 79, gate, 92, 0.8, gateVoicing);
            }
            if (s.plays(LEAD, bar)) {
                melody(s, LEAD, bar, anthem, 4, 102);
                if (s.section(bar).kind() == Kind.DROP) melody(s, LEAD, bar, anthem, 5, 76);
            }
        }

        s.describe(BASS, "Bajo de trance (saw filtrado o Sylenth 'rolling bass'), A1–A2, notas cortas; sidechain fuerte.");
        s.describe(ARP, "Pluck de trance con delay 3/16 y reverb; CC 74 abre el filtro en el build.");
        s.describe(CHORDS, "Supersaw (Serum/Spire/Sylenth, 7 voces, detune ~0.3) por el trance gate; reverb grande.");
        s.describe(PAD, "Pad de cuerdas/supersaw lento para el breakdown y el build.");
        s.describe(LEAD, "Lead anthem supersaw, con la octava superior en el drop 2; delay 1/4 y reverb hall.");
        s.describe(OPEN_HAT, "Open hat en contratiempo, protagonista del groove de trance.");
        s.describe(RISER, "Riser de ruido de 16 compases en el breakdown; CC 74 al filtro.");
        s.productionNote("Progresión Am – F – C – G (i–VI–III–VII), 2 compases por acorde: la clásica del uplifting.");
        s.productionNote("El breakdown presenta el anthem sin batería y el roll de 16 compases lleva al drop 2, que lo repite con todo.");
    }
}
