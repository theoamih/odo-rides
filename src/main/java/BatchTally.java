import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.triplog.TripLogs;

import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

// Odo Rides: daily driver settlement.
// Reads the day's trip logs, split across many files, and totals what each driver
// earned, in pesewas. This class is just the command line: "run" settles the day and
// prints the report, "stress" checks it many times over, "generate" makes sample data.
public class BatchTally {

    static final int FILES = 150;
    static final int RECORDS_PER_FILE = 60;
    static final Path DATA = Paths.get("data");

    // How many files are settled at once in a normal run.
    static final int RUN_THREADS = 8;

    // One minute by default. You can shorten it with -Dsettlement.timeout.ms=... to test the timeout.
    static final Duration SETTLEMENT_TIMEOUT = Duration.ofMillis(
            Long.getLong("settlement.timeout.ms", SettlementCoordinator.DEFAULT_TIMEOUT.toMillis()));

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> {
                try {
                    runOnce();
                } catch (SettlementException ex) {
                    System.err.println("Settlement failed, no earnings reported: " + ex.getMessage());
                    System.exit(1);
                }
            }
        }
    }

    static void runOnce() throws SettlementException, InterruptedException {
        Settlement day = new SettlementCoordinator(SETTLEMENT_TIMEOUT).settle(DATA, RUN_THREADS);
        System.out.println("Earnings per driver (pesewas):");
        new TreeMap<>(day.earningsByDriver()).forEach((k, v) -> System.out.println("  " + k + ": " + v));
        System.out.println("Pool fares collected: " + day.poolFares() + " (" + day.poolNotes().size() + " pool trips)");
        System.out.println("Total paid to drivers: " + day.totalEarnings());
    }

    // ---------------------------------------------------------------- generate
    static void generate() throws IOException {
        Files.createDirectories(DATA);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) Files.delete(p);
        }
        Random rnd = new Random(42);
        long expectedGrand = 0, expectedScalar = 0;
        Set<String> expectedWarnings = new HashSet<>();
        for (int i = 0; i < FILES; i++) {
            StringBuilder sb = new StringBuilder();
            int hour = i % 15 + 6;
            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String driver = String.format("DRIVER_%02d", rnd.nextInt(12) + 1);
                String trip = String.format("T%03d-%02d", i + 1, j + 1);
                long fare = 1500 + rnd.nextInt(6000);
                if (rnd.nextInt(14) == 0) {
                    sb.append(driver).append(',').append(trip).append(",POOL,").append(fare).append('\n');
                    expectedGrand += fare * 70 / 100;
                    expectedScalar += fare;
                    expectedWarnings.add("Pool trip " + trip + " for " + driver + ": fare " + fare + ", driver share 70%");
                } else {
                    sb.append(driver).append(',').append(trip).append(",STANDARD,").append(fare).append('\n');
                    expectedGrand += fare * 80 / 100;
                }
            }
            Files.writeString(DATA.resolve(String.format("trips_%03d_h%02d.log", i + 1, hour)), sb.toString());
        }
        Files.writeString(DATA.resolve("EXPECTED.txt"),
                expectedGrand + "," + expectedScalar + "," + expectedWarnings.size() + "\n");
        System.out.println("Generated " + FILES + " files. Expected: grand total " + expectedGrand
                + ", pool fares " + expectedScalar + ", " + expectedWarnings.size() + " pool settlement notes.");
    }

    // ---------------------------------------------------------------- stress
    static void stress(int runs, int threads) throws Exception {
        String[] e = Files.readString(DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expGrand = Long.parseLong(e[0]), expScalar = Long.parseLong(e[1]);
        int expWarnings = Integer.parseInt(e[2]);
        AtomicInteger crashedWorkers = new AtomicInteger();
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> crashedWorkers.incrementAndGet());
        TripLogs.resetReaderCounts();
        SettlementCoordinator coordinator = new SettlementCoordinator(SETTLEMENT_TIMEOUT);
        int wrong = 0, crashedRuns = 0, shown = 0;
        for (int i = 0; i < runs; i++) {
            int before = crashedWorkers.get();
            Settlement day = null;
            String failure = null;
            try {
                day = coordinator.settle(DATA, threads);
            } catch (SettlementException ex) {
                // Failures come back through the Future now, not the uncaught-exception handler,
                // so we have to count them here or the harness would never see them.
                failure = ex.getMessage();
            }
            boolean failed = failure != null;
            boolean crashed = failed || crashedWorkers.get() > before;
            boolean bad = failed || day.totalEarnings() != expGrand || day.poolFares() != expScalar
                    || day.poolNotes().size() != expWarnings;
            if (crashed) crashedRuns++;
            if (bad) wrong++;
            if (failed && shown++ < 10) {
                System.out.println("run " + i + ": settlement failed, a worker thread crashed: " + failure);
            } else if ((crashed || bad) && shown++ < 10) {
                System.out.println("run " + i + ": grand " + day.totalEarnings() + " (expected " + expGrand + "), pool fares "
                        + day.poolFares() + " (expected " + expScalar + "), pool settlement notes " + day.poolNotes().size()
                        + " (expected " + expWarnings + ")" + (crashed ? ", a worker thread crashed" : ""));
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + TripLogs.readersOpened() + ", closed: " + TripLogs.readersClosed());
    }
}
