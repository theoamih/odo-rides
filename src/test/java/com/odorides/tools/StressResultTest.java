package com.odorides.tools;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StressResultTest {

    @Test
    void passesWhenEveryRunIsRightAndEveryReaderIsClosed() {
        assertTrue(new StressResult(200, 4, 0, 0, List.of(), 30000, 30000).passed());
    }

    @Test
    void failsWhenAnyRunIsWrong() {
        StressResult result = new StressResult(200, 4, 0, 1, List.of("run 7: ..."), 30000, 30000);

        assertFalse(result.passed());
        assertEquals(1, result.wrong());
        assertEquals(199, result.correct());
    }

    @Test
    void failsWhenAReaderIsLeftOpenEvenIfEveryRunIsRight() {
        assertFalse(new StressResult(200, 4, 0, 0, List.of(), 30000, 29999).passed());
    }
}
