package com.odorides.tools;

import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.triplog.TripLogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Settles the same day over and over and checks every result against the expected answers,
 * so problems that only show up now and then get a chance to appear.
 *
 * <p>The output lines are kept the same as the original harness, so before-and-after
 * evidence can be compared line for line. The one addition is the per-driver check: a run
 * is also wrong when any single driver's total is off, even if the grand total is right.
 */
public final class StressHarness {

    private static final int MAX_RUNS_SHOWN = 10; // only the first few bad runs are printed in full

    // The three values in EXPECTED.txt, in order.
    private static final int EXPECTED_EARNINGS = 0;
    private static final int EXPECTED_POOL_FARES = 1;
    private static final int EXPECTED_NOTES = 2;

    private StressHarness() {
    }

    public static void run(Path folder, int runs, int threads, SettlementCoordinator coordinator)
            throws IOException, InterruptedException {
        String[] expected = Files.readString(folder.resolve(DataGenerator.EXPECTED_FILE)).trim().split(",");
        long expEarnings = Long.parseLong(expected[EXPECTED_EARNINGS]);
        long expPoolFares = Long.parseLong(expected[EXPECTED_POOL_FARES]);
        int expNotes = Integer.parseInt(expected[EXPECTED_NOTES]);
        Map<String, Long> expByDriver = readExpectedByDriver(folder);

        TripLogs.resetReaderCounts();
        int wrong = 0;
        int failedRuns = 0;
        int wrongDriverRuns = 0;
        int shown = 0;
        for (int i = 0; i < runs; i++) {
            Settlement day;
            try {
                day = coordinator.settle(folder, threads);
            } catch (SettlementException e) {
                // Any worker that fails now ends up here, so this is what "crashed" means.
                failedRuns++;
                wrong++;
                if (shown++ < MAX_RUNS_SHOWN) {
                    System.out.println("run " + i + ": settlement failed, a worker thread crashed: " + e.getMessage());
                }
                continue;
            }
            List<String> wrongDrivers = wrongDrivers(day.earningsByDriver(), expByDriver);
            boolean bad = day.totalEarnings() != expEarnings || day.poolFares() != expPoolFares
                    || day.poolNotes().size() != expNotes || !wrongDrivers.isEmpty();
            if (!wrongDrivers.isEmpty()) {
                wrongDriverRuns++;
            }
            if (bad) {
                wrong++;
                if (shown++ < MAX_RUNS_SHOWN) {
                    System.out.println("run " + i + ": grand " + day.totalEarnings() + " (expected " + expEarnings
                            + "), pool fares " + day.poolFares() + " (expected " + expPoolFares
                            + "), pool settlement notes " + day.poolNotes().size() + " (expected " + expNotes + ")"
                            + (wrongDrivers.isEmpty() ? "" : ", wrong drivers: " + String.join(", ", wrongDrivers)));
                }
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + failedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- runs where a driver's own total was wrong: " + wrongDriverRuns);
        System.out.println("--- log readers opened: " + TripLogs.readersOpened() + ", closed: " + TripLogs.readersClosed());
    }

    // One line per driver, "DRIVER_01,123456", as DataGenerator writes it.
    private static Map<String, Long> readExpectedByDriver(Path folder) throws IOException {
        Path file = folder.resolve(DataGenerator.EXPECTED_BY_DRIVER_FILE);
        if (!Files.exists(file)) {
            throw new IOException(file + " is missing. Run \"generate\" to make it.");
        }
        Map<String, Long> byDriver = new TreeMap<>();
        for (String line : Files.readAllLines(file)) {
            if (!line.isBlank()) {
                String[] parts = line.split(",");
                byDriver.put(parts[0], Long.parseLong(parts[1]));
            }
        }
        return byDriver;
    }

    // Every driver whose total doesn't match, written as "DRIVER_03 got X (expected Y)".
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
}
