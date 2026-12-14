package com.algorithmic.music.adapter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoggingOutputAdapterTest {

    @Test
    void countsTicksLateEnoughToBeAStall() {
        LoggingOutputAdapter adapter = new LoggingOutputAdapter(false);
        adapter.recordJitter(5_000);                                       // normal jitter
        adapter.recordJitter(LoggingOutputAdapter.STALL_NANOS - 1);
        adapter.recordJitter(LoggingOutputAdapter.STALL_NANOS);
        adapter.recordJitter(237_000_000);                                 // a 237 ms pause

        assertEquals(2, adapter.getStallCount());
        assertEquals(237_000, adapter.getMaxJitterMicros());
    }
}
