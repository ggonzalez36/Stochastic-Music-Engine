package com.algorithmic.music.live;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LiveShellTest {

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity", "1e9", "0", "-130", "39", "301", "fast"})
    void bpmCommandRejectsInvalidTempos(String input) {
        assertThrows(IllegalArgumentException.class, () -> LiveShell.parseBpm(input));
    }

    @ParameterizedTest
    @ValueSource(strings = {"40", "132", "300"})
    void bpmCommandAcceptsTemposInTheRange(String input) {
        assertEquals(Double.parseDouble(input), LiveShell.parseBpm(input));
    }
}
