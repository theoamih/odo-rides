package com.odorides.tools;

import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.settlement.WorkerCrashedException;
import com.odorides.triplog.TripLogs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Settles the same day over and over and checks every run against the expected answers,
 * so problems that only show up now and then get a chance to appear.
 */
public final class StressHarness {

    private StressHarness() {
    }

    public static StressResult run(Path folder, int runs, int threads, SettlementCoordinator coordinator)
            throws IOException, InterruptedException {

        ExpectedAnswers expected = ExpectedAnswers.loadFrom(folder);
        TripLogs.resetReaderCounts();

        List<String> problems = new ArrayList<>();
        int crashed = 0;
        int wrongDriver = 0;

        for (int run = 0; run < runs; run++) {
            Settlement day;
            try {
                day = coordinator.settle(folder, threads);
            } catch (WorkerCrashedException e) {
                crashed++;
                problems.add("run " + run + ": settlement failed, a worker thread crashed: " + e.getMessage());
                continue;
            } catch (SettlementException e) {
                // A bad file or running out of time. Wrong, but not a crashed worker.
                problems.add("run " + run + ": settlement failed: " + e.getMessage());
                continue;
            }

            List<String> wrongDrivers = wrongDrivers(day.earningsByDriver(), expected.earningsByDriver());
            if (!wrongDrivers.isEmpty()) {
                wrongDriver++;
            }

            boolean isCorrectTotalEarnings = day.totalEarnings() == expected.earnings();
            boolean isCorrectPoolFares = day.poolFares() == expected.poolFares();
            boolean isCorrectPoolNotes = day.poolNotes().equals(expected.poolNotes());
            boolean isCorrectForEveryDriver = wrongDrivers.isEmpty();

            boolean right = isCorrectTotalEarnings && isCorrectPoolFares && isCorrectPoolNotes && isCorrectForEveryDriver;

            if (!right) {
                problems.add("run " + run
                        + ": grand " + day.totalEarnings() + " (expected " + expected.earnings()
                        + "), pool fares " + day.poolFares() + " (expected " + expected.poolFares()
                        + "), pool settlement notes " + day.poolNotes().size() + " (expected " + expected.poolNotes().size() + ")"
                        + (isCorrectPoolNotes ? "" : ", " + notesDifference(day.poolNotes(), expected.poolNotes()))
                        + (isCorrectForEveryDriver ? "" : ", wrong drivers: " + String.join(", ", wrongDrivers)));
            }
        }

        return new StressResult(runs, threads, crashed, wrongDriver, problems,
                TripLogs.readersOpened(), TripLogs.readersClosed());
    }

    // "DRIVER_03 got 2675931 (expected 2679341)" for each driver who is off.
    // A driver missing from either side counts as having 0.
    private static List<String> wrongDrivers(Map<String, Long> actual, Map<String, Long> expected) {
        Set<String> everyone = new TreeSet<>(expected.keySet());
        everyone.addAll(actual.keySet());

        List<String> wrong = new ArrayList<>();

        for (String driver : everyone) {
            long got = actual.getOrDefault(driver, 0L);
            long want = expected.getOrDefault(driver, 0L);
            if (got != want) {
                wrong.add(driver + " got " + got + " (expected " + want + ")");
            }
        }

        return wrong;
    }

    // "pool notes: 2 missing, 1 not expected"
    private static String notesDifference(Set<String> actual, Set<String> expected) {
        Set<String> missing = new HashSet<>(expected);
        missing.removeAll(actual);

        Set<String> notExpected = new HashSet<>(actual);
        notExpected.removeAll(expected);

        return "pool notes: " + missing.size() + " missing, " + notExpected.size() + " not expected";
    }
}
