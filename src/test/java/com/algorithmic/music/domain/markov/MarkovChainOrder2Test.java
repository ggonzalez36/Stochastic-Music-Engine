package com.algorithmic.music.domain.markov;

import com.algorithmic.music.domain.model.Pitch;
import com.algorithmic.music.domain.model.TransitionState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkovChainOrder2Test {

    private static final Pitch C4 = Pitch.of("C", 4);
    private static final Pitch D4 = Pitch.of("D", 4);
    private static final Pitch E4 = Pitch.of("E", 4);
    private static final Pitch F4 = Pitch.of("F", 4);
    private static final Pitch G4 = Pitch.of("G", 4);

    /** Trained on C D E F C: every observed pair has exactly one continuation. */
    private static MarkovChainOrder2<Pitch> scaleChain() {
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();
        chain.train(List.of(C4, D4, E4, F4, C4));
        chain.compile();
        return chain;
    }

    @Test
    void observedPairsFollowTheirOnlyContinuation() {
        MarkovChainOrder2<Pitch> chain = scaleChain();

        assertEquals(E4, chain.next(C4, D4));
        assertEquals(F4, chain.next(D4, E4));
        assertEquals(C4, chain.next(E4, F4));
        assertEquals(4, chain.vocabularySize());
        assertEquals(3, chain.order2StateCount());
    }

    @Test
    void unseenPairBacksOffToOrderOne() {
        // (F4, D4) was never observed, but D4 -> E4 was.
        assertEquals(E4, scaleChain().next(F4, D4));
    }

    @Test
    void unseenStateBacksOffToThePrior() {
        // G4 never appears: the chain falls back to the vocabulary and still returns a known pitch.
        MarkovChainOrder2<Pitch> chain = scaleChain();
        SplittableRandom random = new SplittableRandom(1);
        for (int i = 0; i < 1_000; i++) {
            Pitch next = chain.next(TransitionState.of(G4, G4), random);
            assertTrue(List.of(C4, D4, E4, F4).contains(next), () -> "unexpected " + next);
        }
    }

    @Test
    void orderTwoContextChangesTheDistribution() {
        // After (C, E) the melody always goes to G; after (D, E) always to C. Order 1 alone would mix them.
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();
        chain.train(List.of(C4, E4, G4, D4, E4, C4, E4, G4, D4, E4, C4));
        chain.compile();
        SplittableRandom random = new SplittableRandom(2);

        for (int i = 0; i < 1_000; i++) {
            assertEquals(G4, chain.next(TransitionState.of(C4, E4), random));
            assertEquals(C4, chain.next(TransitionState.of(D4, E4), random));
        }
    }

    @Test
    void recordedWeightsShapeTheOutcome() {
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();
        chain.recordTransition(C4, D4, E4, 3.0);
        chain.recordTransition(C4, D4, F4, 1.0);
        chain.compile();
        SplittableRandom random = new SplittableRandom(3);

        int e = 0;
        int draws = 40_000;
        for (int i = 0; i < draws; i++) if (chain.next(TransitionState.of(C4, D4), random).equals(E4)) e++;
        assertEquals(0.75, (double) e / draws, 0.02);
    }

    @Test
    void longWalkOnTheCorpusNeverDeadEnds() {
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();
        chain.train(ScaleCorpus.melodicTechnoLeadCorpus());
        chain.compile();
        SplittableRandom random = new SplittableRandom(4);

        TransitionState<Pitch> state = TransitionState.of(Pitch.of("D", 4), Pitch.of("F", 4));
        for (int i = 0; i < 100_000; i++) {
            Pitch next = chain.next(state, random);
            assertNotNull(next, "step " + i);
            assertFalse(next.isRest(), "rest at step " + i);
            state = state.shift(next);
        }
    }

    @Test
    void sameSeedGivesTheSameMelody() {
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();
        chain.train(ScaleCorpus.melodicTechnoLeadCorpus());
        chain.compile();

        assertEquals(walk(chain, 42), walk(chain, 42));
    }

    @Test
    void rejectsUnusableTraining() {
        MarkovChainOrder2<Pitch> chain = new MarkovChainOrder2<>();

        assertThrows(IllegalArgumentException.class, () -> chain.train(List.of(C4, D4)));
        assertThrows(IllegalStateException.class, () -> chain.next(C4, D4));
    }

    private static List<Pitch> walk(MarkovChainOrder2<Pitch> chain, long seed) {
        SplittableRandom random = new SplittableRandom(seed);
        TransitionState<Pitch> state = TransitionState.of(Pitch.of("D", 4), Pitch.of("F", 4));
        List<Pitch> melody = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            Pitch next = chain.next(state, random);
            melody.add(next);
            state = state.shift(next);
        }
        return melody;
    }
}
