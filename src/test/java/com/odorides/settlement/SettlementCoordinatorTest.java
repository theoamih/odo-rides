package com.odorides.settlement;

import com.odorides.tools.DataGenerator;
import com.odorides.tools.ExpectedAnswers;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettlementCoordinatorTest {

    private static final SettlementCoordinator ONE_MINUTE = new SettlementCoordinator(Duration.ofMinutes(1));

    @TempDir
    Path folder;

    @ParameterizedTest(name = "{0} threads")
    @ValueSource(ints = {1, 2, 4, 16})
    void givesTheRightAnswerOnAnyNumberOfThreads(int threads) throws Exception {
        ExpectedAnswers expected = DataGenerator.generate(folder);

        Settlement day = ONE_MINUTE.settle(folder, threads);

        assertEquals(expected.earningsByDriver(), day.earningsByDriver());
        assertEquals(expected.earnings(), day.totalEarnings());
        assertEquals(expected.poolFares(), day.poolFares());
        assertEquals(expected.poolNotes(), day.poolNotes());
    }

    @Test
    void oneBadFileFailsTheWholeDay() throws Exception {
        DataGenerator.generate(folder);
        Path file = folder.resolve("trips_075_h20.log");
        Files.writeString(file, "DRIVER_01,T075-61,STANDARD,abc\n", StandardOpenOption.APPEND);

        SettlementException e = assertThrows(SettlementException.class, () -> ONE_MINUTE.settle(folder, 4));

        assertEquals(file + " line 61: fare is not a whole number: abc", e.getMessage());
    }

    @Test
    void amountsTooBigToAddUpFailTheDayInsteadOfWrappingRound() throws Exception {
        DataGenerator.generate(folder);
        Path file = folder.resolve("trips_050_h10.log");
        Files.writeString(file, "DRIVER_01,T050-61,STANDARD,9223372036854775000\n", StandardOpenOption.APPEND);

        SettlementException e = assertThrows(SettlementException.class, () -> ONE_MINUTE.settle(folder, 4));

        assertEquals(file + ": the amounts are too big to add up safely", e.getMessage());
    }

    @Test
    void aFolderWithNoLogsIsNotADayWithNoTrips() {
        SettlementException e = assertThrows(SettlementException.class, () -> ONE_MINUTE.settle(folder, 4));

        assertEquals("no trip logs found in " + folder, e.getMessage());
    }

    @Test
    void runningOutOfTimeGivesNoResult() throws IOException {
        DataGenerator.generate(folder);
        SettlementCoordinator noTimeAtAll = new SettlementCoordinator(Duration.ofNanos(1));

        SettlementException e = assertThrows(SettlementException.class, () -> noTimeAtAll.settle(folder, 1));

        assertTrue(e.getMessage().startsWith("settlement did not finish within the time limit"), e.getMessage());
    }

    @Test
    void refusesATimeLimitOfZeroOrLess() {
        assertThrows(IllegalArgumentException.class, () -> new SettlementCoordinator(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new SettlementCoordinator(Duration.ofSeconds(-1)));
        assertThrows(NullPointerException.class, () -> new SettlementCoordinator(null));
    }
}
