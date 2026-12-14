package com.algorithmic.music.timing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TickEventTest {

    private static TickEvent tick(long index, int ppq) {
        return new TickEvent(index, 1_000, 1_250, 130, ppq);
    }

    @ParameterizedTest(name = "ppq {0}")
    @ValueSource(ints = {4, 8, 24, 96})
    void sixteenthStepsAreTheSameAtAnyResolution(int ppq) {
        List<Integer> steps = new ArrayList<>();
        for (long t = 0; t < ppq * 4L * 2; t++) {
            int step = tick(t, ppq).sixteenthInBar();
            if (step >= 0) steps.add(step);
        }

        List<Integer> twoBars = new ArrayList<>();
        for (int bar = 0; bar < 2; bar++) for (int s = 0; s < 16; s++) twoBars.add(s);
        assertEquals(twoBars, steps);
    }

    @Test
    void ticksBetweenSixteenthsHaveNoStep() {
        assertEquals(-1, tick(1, 24).sixteenthInBar());
        assertEquals(1, tick(6, 24).sixteenthInBar());
        assertEquals(0, tick(96, 24).sixteenthInBar());
    }

    @Test
    void beatAndBarBoundaries() {
        assertTrue(tick(0, 24).isBarStart());
        assertTrue(tick(96, 24).isBarStart());
        assertFalse(tick(24, 24).isBarStart());
        assertTrue(tick(24, 24).isDownbeat());
        assertFalse(tick(25, 24).isDownbeat());
        assertEquals(1.5, tick(36, 24).beatPosition());
        assertEquals(0.0, tick(96, 24).beatPosition());
    }

    @Test
    void jitterIsActualMinusScheduled() {
        assertEquals(250, tick(0, 4).jitterNanos());
        assertEquals(0.25, tick(0, 4).jitterMicros());
    }
}
