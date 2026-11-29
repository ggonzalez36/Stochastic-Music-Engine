package com.algorithmic.music.genre;

import com.algorithmic.music.arrange.Arrangement;
import com.algorithmic.music.arrange.Part;
import com.algorithmic.music.arrange.Section;
import com.algorithmic.music.arrange.Section.Kind;
import com.algorithmic.music.compose.Key;
import com.algorithmic.music.compose.Progression;
import com.algorithmic.music.compose.Scale;
import com.algorithmic.music.compose.StepPattern;
import com.algorithmic.music.domain.markov.MarkovChainOrder2;
import com.algorithmic.music.domain.model.TransitionState;
import com.algorithmic.music.render.Score;

import java.util.List;
import java.util.SplittableRandom;

import static com.algorithmic.music.arrange.Part.*;
import static com.algorithmic.music.genre.TechnoGenre.concat;

/**
 * Acid techno, 138 BPM, E phrygian (9A). The star is a TB-303 style 16-step line with accents,
 * slides (overlapping notes, which 303 emulations play as glides) and octave jumps, driven by
 * long cutoff (CC 74) and resonance (CC 71) sweeps. A second, mutated pattern takes over in the
 * last drop.
 */
public final class AcidTechnoGenre extends BaseGenre {

    private static final Key KEY = Key.of("E", Scale.PHRYGIAN);
    // Phrygian degrees: 1 is the flat second that gives acid its menace.
    private static final List<List<Integer>> ACID_CORPUS = List.of(
        List.of(0, 0, 7, 0, 1, 0, 3, 0, 0, 4, 3, 1, 0, 7, 6, 0),
        List.of(0, 1, 0, 3, 4, 3, 1, 0, 0, 0, 6, 7, 6, 4, 3, 1),
        List.of(0, 3, 0, 7, 0, 3, 4, 1, 0, 0, 1, 3, 0, 6, 0, 1)
    );

    /** One step of a 303 pattern. */
    record AcidStep(boolean note, int degree, boolean octaveUp, boolean accent, boolean slide) {}

    @Override public String id() { return "acid-techno"; }
    @Override public String displayName() { return "Acid Techno"; }
    @Override public double bpm() { return 138; }
    @Override protected Key key() { return KEY; }

    @Override
    protected Arrangement arrangement() {
        Part[] drums = {KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM, CRASH};
        return new Arrangement(List.of(
            Section.of("Intro", Kind.INTRO, 16, 0.6, KICK, CLOSED_HAT),
            Section.of("Intro 2", Kind.INTRO, 16, 0.7, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM),
            Section.of("Groove", Kind.GROOVE, 32, 0.8, concat(drums, BASS, ACID)),
            Section.of("Build", Kind.BUILD, 16, 0.9, concat(drums, BASS, ACID, RISER)).withBuild(8),
            Section.of("Drop", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, ACID)),
            Section.of("Breakdown", Kind.BREAKDOWN, 16, 0.65, ACID, CHORDS, CLOSED_HAT, SNARE, RISER, CRASH).withBuild(8),
            Section.of("Drop 2", Kind.DROP, 32, 1.0, concat(drums, RIDE, BASS, ACID, CHORDS)),
            Section.of("Outro", Kind.OUTRO, 16, 0.75, KICK, CLOSED_HAT, OPEN_HAT, CLAP, PERC, SNARE, TOM),
            Section.of("Outro 2", Kind.OUTRO, 16, 0.6, KICK, CLOSED_HAT)
        ));
    }

    @Override
    protected DrumSpec drums() {
        return new DrumSpec(
            125,
            StepPattern.parse("xxXx xxXx xxXx xxXx"), 70,
            StepPattern.parse("..x. ..x. ..x. ..x."), 96,
            StepPattern.parse(".... x... .... x..."), 114,
            StepPattern.parse("..x. .x.. ...x .x.."), 78,
            StepPattern.parse("oxox oxox oxox oxox"), 56,   // unused: acid sections have no shaker
            StepPattern.parse("..x. ..x. ..x. ..x."), 76
        );
    }

    @Override
    protected void composeParts(Score s) {
        SplittableRandom rng = s.random("acid");
        MarkovChainOrder2<Integer> chain = new MarkovChainOrder2<>();
        ACID_CORPUS.forEach(chain::train);
        chain.compile();
        AcidStep[] patternA = generate(chain, rng);
        AcidStep[] patternB = mutate(patternA, chain, rng);

        Progression tonic = new Progression(KEY, 8, 0);
        Progression darkChords = new Progression(KEY, 2, 0, 1);      // i  bII (phrygian)
        StepPattern subPattern = StepPattern.parse("..x. ..x. ..x. ..x.");
        StepPattern chordPattern = StepPattern.parse("x... .... ..x. ....");
        List<Integer> chordVoicing = null;

        for (int bar = 0; bar < s.totalBars(); bar++) {
            Section section = s.section(bar);
            // The 303 line stays on the E pedal, so under the drops everything else does too.
            // The i–bII move is kept for the breakdown, where no sub bass plays under it.
            if (s.plays(BASS, bar)) bass(s, BASS, bar, tonic, subPattern, null, 1, 100, 1.2);
            if (s.plays(ACID, bar)) {
                boolean secondDrop = section.name().equals("Drop 2");
                boolean phraseEnd = Drums.phraseEnd(s, bar);
                AcidStep[] pattern = secondDrop ^ phraseEnd ? patternB : patternA;
                playAcid(s, bar, pattern);
                automateAcid(s, bar);
            }
            if (s.plays(CHORDS, bar)) {
                Progression harmony = section.kind() == Kind.BREAKDOWN ? darkChords : tonic;
                chordVoicing = gatedChords(s, CHORDS, bar, harmony, 3, 52, 71, chordPattern, 86, 6, chordVoicing);
            }
        }

        s.describe(ACID, "Emulación de TB-303 (ABL3, Phoscyon, TB-03, Acid V). Las notas solapadas son slides: activa glide/legato. "
            + "CC 74 = cutoff, CC 71 = resonancia; súbele drive/distorsión.");
        s.describe(BASS, "Sub sinusoidal en E1, solo contratiempos; deja el medio para el 303.");
        s.describe(CHORDS, "Stab oscuro con reverb grande y delay: i – bII frigio en el breakdown, solo i en el drop 2.");
        s.describe(KICK, "Kick duro y saturado (909 con overdrive).");
        s.describe(CLOSED_HAT, "Hats 909 en 16avos con acentos.");
        s.productionNote("El patrón B (mutación del A) aparece al final de cada frase y es el principal en el drop 2.");
        s.productionNote("Para más acid en vivo, mueve tú el cutoff y la resonancia encima de la automatización.");
    }

    private static AcidStep[] generate(MarkovChainOrder2<Integer> chain, SplittableRandom rng) {
        AcidStep[] steps = new AcidStep[16];
        int prev2 = 0;
        int prev1 = 0;
        for (int i = 0; i < 16; i++) {
            boolean note = i == 0 || rng.nextDouble() > 0.22;
            int degree = chain.next(TransitionState.of(prev2, prev1), rng);
            boolean octave = degree >= 7 || rng.nextDouble() < 0.15;
            int folded = i == 0 ? 0 : strongBeatSafe(i, Math.floorMod(degree, 7));
            steps[i] = new AcidStep(note, folded, octave, rng.nextDouble() < 0.3, rng.nextDouble() < 0.22);
            prev2 = prev1;
            prev1 = degree;
        }
        return steps;
    }

    /**
     * On the beats (steps 0, 4, 8, 12) the line must agree with the E pedal: the flat second (F)
     * and the fourth (A) move to the nearest chord tone. They stay free on off-beats, where the
     * phrygian rub gives acid its bite without muddying the downbeats.
     */
    private static int strongBeatSafe(int step, int degree) {
        if (step % 4 != 0) return degree;
        return switch (degree) {
            case 1 -> 0;    // F  -> E
            case 3 -> 4;    // A  -> B
            default -> degree;
        };
    }

    /** Changes three or four steps of a pattern: same identity, fresh detail. */
    private static AcidStep[] mutate(AcidStep[] source, MarkovChainOrder2<Integer> chain, SplittableRandom rng) {
        AcidStep[] copy = source.clone();
        int changes = 3 + rng.nextInt(2);
        for (int c = 0; c < changes; c++) {
            int i = 1 + rng.nextInt(15);
            AcidStep old = copy[i];
            int degree = strongBeatSafe(i,
                Math.floorMod(chain.next(TransitionState.of(copy[i - 1].degree(), old.degree()), rng), 7));
            copy[i] = new AcidStep(true, degree, rng.nextDouble() < 0.3, !old.accent(), rng.nextDouble() < 0.3);
        }
        return copy;
    }

    private static void playAcid(Score s, int bar, AcidStep[] pattern) {
        int normal = energyVelocity(s, bar, 86);
        boolean skipNext = false;
        for (int i = 0; i < 16; i++) {
            AcidStep step = pattern[i];
            if (skipNext) {
                skipNext = false;
                continue;
            }
            if (!step.note()) continue;
            int pitch = acidPitch(step);
            long start = Score.tick(bar, i);
            long length = Score.STEP / 2;
            if (step.slide() && i < 15 && pattern[i + 1].note()) {
                if (acidPitch(pattern[i + 1]) == pitch) {
                    // Slide into the same pitch is a tie: one held note, no retrigger.
                    length = Score.STEP + Score.STEP / 2;
                    skipNext = true;
                } else {
                    // Overlap into the next note; 303 emulations play the overlap as a glide.
                    length = Score.STEP + Score.STEP / 4;
                }
            }
            s.noteTicks(ACID, start, length, pitch, step.accent() ? Math.min(127, normal + 34) : normal);
        }
    }

    private static int acidPitch(AcidStep step) {
        return KEY.midi(step.degree() + (step.octaveUp() ? 7 : 0), 2);
    }

    private static void automateAcid(Score s, int bar) {
        double[] range = cutoff(s, bar);
        boolean breakdown = s.section(bar).kind() == Kind.BREAKDOWN;
        for (int i = 0; i < 8; i++) {
            double t = bar + i / 8.0;
            double lfo = 0.12 * Math.sin(2 * Math.PI * t / 4.0);            // 4-bar squelch cycle
            double value = 0.15 + 0.85 * (range[0] + (range[1] - range[0]) * i / 8.0) + lfo;
            s.control(ACID, Score.tick(bar, i * 2), 74, (int) Math.round(127 * Math.clamp(value, 0.05, 1.0)));
        }
        s.control(ACID, Score.tick(bar, 0), 71, breakdown ? 105 : 80);
    }
}
