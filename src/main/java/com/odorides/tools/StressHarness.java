package com.odorides.tools;

import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.triplog.TripLogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Settles the same day over and over and checks every result against EXPECTED.txt,
 * so problems that only show up now and then get a chance to appear.
 *
 * <p>The output lines are kept the same as the original harness, so before-and-after
 * evidence can be compared line for line.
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

        TripLogs.resetReaderCounts();
        int wrong = 0;
        int failedRuns = 0;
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
            boolean bad = day.totalEarnings() != expEarnings || day.poolFares() != expPoolFares
                    || day.poolNotes().size() != expNotes;
            if (bad) {
                wrong++;
                if (shown++ < MAX_RUNS_SHOWN) {
                    System.out.println("run " + i + ": grand " + day.totalEarnings() + " (expected " + expEarnings
                            + "), pool fares " + day.poolFares() + " (expected " + expPoolFares
                            + "), pool settlement notes " + day.poolNotes().size() + " (expected " + expNotes + ")");
                }
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + failedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + TripLogs.readersOpened() + ", closed: " + TripLogs.readersClosed());
    }
}
