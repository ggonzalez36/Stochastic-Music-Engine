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

/**
 * Dark peak-time techno, 132 BPM, F minor (4A).
 *
 * <p>Energy is built the way techno DJs expect: elements enter one by one inside sections (open
 * hats halfway through the second intro, the riff halfway through the groove, stabs eight bars
 * into the drop), so the track grows instead of switching on in blocks. A punchy kick and a sub
 * rumble pedal on F carry the weight; a one-bar hypnotic riff stays dark under a mostly closed
 * filter that only opens fully at the peak. A 32-bar breakdown strips back to pad and riff, then
 * rebuilds over 16 bars into a second drop that is the real peak: denser stabs, the riff's
 * variation as the main figure, a brighter filter and a dark pad underneath.
 */
public final class TechnoGenre extends BaseGenre {

    private static final Key KEY = Key.of("F", Scale.NATURAL_MINOR);
    private static final List<List<Integer>> RIFF_CORPUS = List.of(
        List.of(0, 0, 3, 0, 5, 0, 3, 2, 0, 7, 0, 3, 0, 6, 5, 3),
        List.of(0, 2, 0, 3, 0, 4, 3, 2, 0, 0, 7, 0, 5, 3, 2, 0),
        List.of(0, 3, 4, 3, 0, -2, 0, 3, 0, 5, 4, 3, 2, 0, -1, 0),
        List.of(0, 0, -2, 0, 3, 0, -2, -3, 0, 0, 5, 3, 0, -2, 0, 0)
    );
    private static final String[] RIFF_RHYTHMS = {
        "x..x ..x. x..x .x..",
        "x.x. .x.. x.x. ..x.",
        "x..x .x.. ..x. x.x.",
        "x... x.x. ..x. x..x"
    };

    @Override public String id() { return "techno"; }
    @Override public String displayName() { return "Techno"; }
    @Override public double bpm() { return 132; }
    @Override protected Key key() { return KEY; }

    @Override
    protected Arrangement arrangement() {
        Part[] groove = {KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM, CRASH};
        return new Arrangement(List.of(
            Section.of("Intro", Kind.INTRO, 16, 0.55, KICK, CLOSED_HAT, PERC),
            Section.of("Intro 2", Kind.INTRO, 16, 0.65, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM)
                .entering(OPEN_HAT, 8),
            Section.of("Groove", Kind.GROOVE, 32, 0.75, concat(groove, RUMBLE, LEAD))
                .entering(SHAKER, 8).entering(LEAD, 16),
            Section.of("Build", Kind.BUILD, 16, 0.85, concat(groove, RIDE, RUMBLE, LEAD, RISER))
                .entering(RIDE, 8).withBuild(8),
            // The first drop holds a little back so the second one reads as the peak.
            Section.of("Drop", Kind.DROP, 32, 0.9, concat(groove, RIDE, RUMBLE, LEAD, CHORDS))
                .entering(CHORDS, 8),
            Section.of("Breakdown", Kind.BREAKDOWN, 32, 0.55, PAD, LEAD, CLOSED_HAT, PERC, SNARE, RISER, CRASH)
                .entering(CLOSED_HAT, 16).entering(PERC, 24).withBuild(16),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(groove, RIDE, RUMBLE, LEAD, CHORDS, PAD))
                .entering(PAD, 16),
            Section.of("Outro", Kind.OUTRO, 16, 0.7, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.55, KICK, CLOSED_HAT, PERC)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            124,
            StepPattern.parse("xoxo Xoxo xoxo Xoxo"), 80,
            StepPattern.parse("..x. ..x. ..x. ..x."), 96,
            StepPattern.parse(".... x... .... x..."), 116,
            StepPattern.parse("...x ..x. .x.. x..o"), 84,
            StepPattern.parse("oxox oxox oxox oxXx"), 62,
            StepPattern.parse("x.x. x.x. x.x. x.x."), 74
        );
    }

    @Override
    protected void composeParts(Score s) {
        Progression pedal = new Progression(KEY, 8, 0);
        Progression dark = new Progression(KEY, 2, 0, 0, 5, 0);      // Fm Fm Db Fm over the F pedal
        SplittableRandom rng = s.random("riff");
        MotifGenerator gen = new MotifGenerator(RIFF_CORPUS, -3, 7);
        StepPattern rhythm = StepPattern.parse(RIFF_RHYTHMS[rng.nextInt(RIFF_RHYTHMS.length)]);
        // Riff: bar 0 of the phrase is the hook; bar 2 (the answer) is its variation.
        List<MelodyNote> phrase = gen.phrase(pedal, 0, rhythm, 1, rng);
        List<MelodyNote> hook = phrase.stream().filter(n -> n.bar() == 0).toList();
        List<MelodyNote> variation = phrase.stream().filter(n -> n.bar() == 2).toList();

        StepPattern rumble = StepPattern.parse(".x__ .x__ .x__ .x__");
        StepPattern stabs = StepPattern.parse("...x .... ..x. ....");          // first drop: sparse
        StepPattern peakStabs = StepPattern.parse("..x. ...x ..x. .x..");      // second drop: driving
        List<Integer> padVoicing = null;
        List<Integer> stabVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            Section section = s.section(bar);
            boolean peak = section.name().equals("Drop 2");
            if (s.plays(RUMBLE, bar)) bass(s, RUMBLE, bar, pedal, rumble, null, 1, 92, 3);
            if (s.plays(LEAD, bar)) {
                // Hook most of the time, variation at phrase ends; at the peak they swap roles.
                boolean phraseEnd = Drums.phraseEnd(s, bar);
                List<MelodyNote> notes = peak ^ phraseEnd ? variation : hook;
                int base = energyVelocity(s, bar, 92);
                for (MelodyNote n : notes) {
                    s.note(LEAD, bar, n.step(), 1.25, KEY.midi(n.degree(), 3), n.accent() ? base + 14 : base);
                }
                riffFilter(s, bar);
            }
            if (s.plays(CHORDS, bar)) {
                stabVoicing = gatedChords(s, CHORDS, bar, dark, 3, 48, 67, peak ? peakStabs : stabs,
                    peak ? 104 : 96, 1.0, stabVoicing);
            }
            if (s.plays(PAD, bar)) padVoicing = pad(s, PAD, bar, dark, 4, 48, 72, peak ? 66 : 76, padVoicing);
        }

        s.describe(KICK, "Kick de techno con pegada (909 o sample), afinado a F; cuerpo corto, ataque marcado.");
        s.describe(RUMBLE, "Rumble: sub en F1 (o la reverb del kick filtrada a ~120 Hz), muy por debajo del kick y con sidechain fuerte.");
        s.describe(LEAD, "Riff hipnótico: sinte mono oscuro (saw/square) con pasa-bajos casi cerrado; asigna CC 74 al cutoff. Delay 3/16.");
        s.describe(CHORDS, "Stab menor oscuro (Fm/Db), seco y con reverb corta; solo desde el drop.");
        s.describe(PAD, "Pad oscuro y ancho (breakdown y segunda mitad del peak), recorte de graves en 200 Hz.");
        s.describe(CLOSED_HAT, "Hat cerrado 909 con ghost notes.");
        s.describe(OPEN_HAT, "Open hat 909 en contratiempo: el motor del groove.");
        s.describe(CLAP, "Clap con reverb de plate corta, bien presente.");
        s.describe(PERC, "Rim/clave seco con delay; panea un poco.");
        s.describe(RISER, "Riser de ruido blanco; asigna CC 74 al filtro del ruido.");
        s.productionNote("La energía crece por capas: open hat (compás 25), shaker (41), riff (49), ride (73), stabs (89).");
        s.productionNote("El riff se repite cada compás y solo cambia al final de cada frase; en el drop 2 la variación pasa a ser la principal.");
        s.productionNote("El filtro del riff (CC 74) está casi cerrado en el groove y solo se abre del todo en el drop 2: ese es el peak.");
    }

    /**
     * Darker cutoff curve than the shared default: barely open in the groove, sweeping through
     * the build, moving around half-open in the first drop and opening most at the peak.
     */
    private static void riffFilter(Score s, int bar) {
        Section section = s.section(bar);
        int inSection = s.barInSection(bar);
        int from = section.entryOf(LEAD);
        double span = Math.max(1, section.bars() - from);
        for (int i = 0; i < 8; i++) {
            double p = (inSection - from + i / 8.0) / span;              // 0..1 across the part's time
            double cycle = Math.sin(2 * Math.PI * (inSection + i / 8.0) / 16.0);
            double value = switch (section.kind()) {
                case GROOVE -> 0.16 + 0.22 * p;
                case BUILD -> 0.38 + 0.45 * p * p;
                case DROP -> section.name().equals("Drop 2") ? 0.66 + 0.12 * cycle : 0.48 + 0.10 * cycle;
                case BREAKDOWN -> 0.20 + 0.45 * p;
                default -> 0.3;
            };
            s.control(LEAD, Score.tick(bar, i * 2), 74, (int) Math.round(127 * Math.clamp(value, 0.0, 1.0)));
        }
    }

    static Part[] concat(Part[] base, Part... extra) {
        Part[] all = new Part[base.length + extra.length];
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(extra, 0, all, base.length, extra.length);
        return all;
    }
}
