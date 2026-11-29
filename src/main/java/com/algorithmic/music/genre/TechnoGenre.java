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
 * Peak-time techno, 132 BPM, F minor (4A). Driving four-on-the-floor, rolling sub rumble between
 * the kicks, a one-bar hypnotic riff that mutates at phrase ends under a moving filter, dark
 * off-beat stabs, and a pad-only breakdown.
 */
public final class TechnoGenre extends BaseGenre {

    private static final Key KEY = Key.of("F", Scale.NATURAL_MINOR);
    private static final List<List<Integer>> RIFF_CORPUS = List.of(
        List.of(0, 0, 3, 0, 5, 0, 3, 2, 0, 7, 0, 3, 0, 6, 5, 3),
        List.of(0, 2, 0, 3, 0, 4, 3, 2, 0, 0, 7, 0, 5, 3, 2, 0),
        List.of(0, 3, 4, 3, 0, -2, 0, 3, 0, 5, 4, 3, 2, 0, -1, 0)
    );
    private static final String[] RIFF_RHYTHMS = {
        "x..x ..x. x..x .x..",
        "x.x. .x.. x.x. ..x.",
        "x..x .x.. ..x. x.x."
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
            Section.of("Intro 2", Kind.INTRO, 16, 0.65, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM),
            Section.of("Groove", Kind.GROOVE, 32, 0.75, concat(groove, RUMBLE, LEAD)),
            Section.of("Build", Kind.BUILD, 16, 0.85, concat(groove, RUMBLE, LEAD, RISER)).withBuild(8),
            Section.of("Drop", Kind.DROP, 32, 1.0, concat(groove, RIDE, RUMBLE, LEAD, CHORDS)),
            Section.of("Breakdown", Kind.BREAKDOWN, 16, 0.6, CLOSED_HAT, PAD, LEAD, SNARE, RISER, CRASH).withBuild(8),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(groove, RIDE, RUMBLE, LEAD, CHORDS)),
            Section.of("Outro", Kind.OUTRO, 16, 0.7, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SHAKER, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.55, KICK, CLOSED_HAT, PERC)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            122,
            StepPattern.parse("xoxo Xoxo xoxo Xoxo"), 78,
            StepPattern.parse("..x. ..x. ..x. ..x."), 92,
            StepPattern.parse(".... x... .... x..."), 112,
            StepPattern.parse("...x ..x. .x.. x..o"), 82,
            StepPattern.parse("oxox oxox oxox oxXx"), 60,
            StepPattern.parse("x.x. x.x. x.x. x.x."), 70
        );
    }

    @Override
    protected void composeParts(Score s) {
        Progression stabs = new Progression(KEY, 2, 0, 0, 5, 6);      // i  i  VI VII, 2 bars each
        SplittableRandom rng = s.random("riff");
        MotifGenerator gen = new MotifGenerator(RIFF_CORPUS, -2, 9);
        StepPattern rhythm = StepPattern.parse(RIFF_RHYTHMS[rng.nextInt(RIFF_RHYTHMS.length)]);
        // Riff: bar 0 of the phrase is the hook; bar 2 (the answer) becomes the phrase-end variation.
        List<MelodyNote> phrase = gen.phrase(new Progression(KEY, 8, 0), 0, rhythm, 1, rng);
        List<MelodyNote> hook = phrase.stream().filter(n -> n.bar() == 0).toList();
        List<MelodyNote> variation = phrase.stream().filter(n -> n.bar() == 2).toList();

        StepPattern rumble = StepPattern.parse(".x__ .x__ .x__ .x__");
        StepPattern stabPattern = StepPattern.parse("...x .... ..x. ...."); // off-beat, syncopated
        List<Integer> padVoicing = null;
        List<Integer> stabVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            if (s.plays(RUMBLE, bar)) {
                bass(s, RUMBLE, bar, new Progression(KEY, 8, 0), rumble, null, 1, 92, 3);
            }
            if (s.plays(LEAD, bar)) {
                List<MelodyNote> notes = Drums.phraseEnd(s, bar) ? variation : hook;
                int base = energyVelocity(s, bar, 96);
                for (MelodyNote n : notes) {
                    s.note(LEAD, bar, n.step(), 1.5, KEY.midi(n.degree(), 3), n.accent() ? base + 12 : base);
                }
                automateCutoff(s, LEAD, bar);
            }
            if (s.plays(CHORDS, bar)) {
                stabVoicing = gatedChords(s, CHORDS, bar, stabs, 3, 53, 72, stabPattern, 100, 1.0, stabVoicing);
            }
            if (s.plays(PAD, bar)) {
                padVoicing = pad(s, PAD, bar, stabs, 4, 53, 79, 78, padVoicing);
            }
        }

        s.describe(KICK, "Kick de techno con cuerpo (909 o sample punchy), afinado a F; cola corta.");
        s.describe(RUMBLE, "Sub sinusoidal o reverb del kick filtrada (rumble), F1; sidechain fuerte al kick.");
        s.describe(LEAD, "Sinte mono oscuro (saw o square) con filtro pasa-bajos; asigna CC 74 al cutoff y añade delay 3/16.");
        s.describe(CHORDS, "Stab menor seco (Juno/Polysynth) con reverb corta; recorta graves.");
        s.describe(PAD, "Pad oscuro con mucho reverb para el breakdown.");
        s.describe(CLOSED_HAT, "Hat cerrado 909, con ghost notes más suaves.");
        s.describe(OPEN_HAT, "Open hat 909 en contratiempo: es el motor del groove.");
        s.describe(PERC, "Rim/clave seco con delay corto; panea un poco.");
        s.describe(RISER, "Riser de ruido blanco; asigna CC 74 al filtro del ruido.");
        s.productionNote("El riff se repite cada compás y cambia solo al final de cada frase de 8: no lo varíes más, la hipnosis es el objetivo.");
        s.productionNote("En el drop automatiza el send de reverb del riff con el cutoff (CC 74) para más movimiento.");
    }

    static Part[] concat(Part[] base, Part... extra) {
        Part[] all = new Part[base.length + extra.length];
        System.arraycopy(base, 0, all, 0, base.length);
        System.arraycopy(extra, 0, all, base.length, extra.length);
        return all;
    }
}
