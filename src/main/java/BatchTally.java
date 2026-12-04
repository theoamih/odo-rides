import com.odorides.trip.Trip;
import com.odorides.trip.TripType;

import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

// Odo Rides: daily driver settlement.
// Reads the day's trip logs, split across many files, and totals what each driver
// earned, in pesewas. On a standard ride the driver keeps 80% of the fare; on a pool
// ride, where the fare is split between riders, the driver keeps 70%. It works most
// days. Run "stress" to see the trouble the finance team keeps hitting.
public class BatchTally {

    static final int FILES = 150;
    static final int RECORDS_PER_FILE = 60;
    static final Path DATA = Paths.get("data");

    // If the whole settlement takes longer than this, we give up and report nothing.
    // One minute, same as the original. You can shorten it with -Dsettlement.timeout.ms=... to test the timeout.
    static final Duration SETTLEMENT_TIMEOUT =
            Duration.ofMillis(Long.getLong("settlement.timeout.ms", Duration.ofMinutes(1).toMillis()));
    // Once we've cancelled, how long we give files that are mid-read to finish up.
    static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(5);

    // Shared tallies. These are final, so they are safe to share... right?
    final Map<String, Long> totals = new ConcurrentHashMap<>();   // pesewas earned per driver
    final AtomicLong poolFares = new AtomicLong();        // pool fares collected, for the pool report
    final Set<String> warnings = ConcurrentHashMap.newKeySet();     // one settlement note per pool trip

    // Counts every log reader opened and closed. The stress mode reports them.
    static final AtomicInteger READERS_OPENED = new AtomicInteger();
    static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> {
                try {
                    new BatchTally().runOnce();
                } catch (SettlementException ex) {
                    System.err.println("Settlement failed, no earnings reported: " + ex.getMessage());
                    System.exit(1);
                }
            }
        }
    }

    // Means the day couldn't be settled properly, so we report nothing rather than a partial total.
    static class SettlementException extends Exception {
        SettlementException(String message) { super(message); }
        SettlementException(String message, Throwable cause) { super(message, cause); }
    }

    // Reads one log file and adds its trips to the shared tallies.
    // If anything in the file is wrong, we stop the whole settlement instead of skipping it.
    void processFile(Path f) throws SettlementException {
        try (BufferedReader r = openLog(f)) {
            String line;
            int lineNumber = 0;
            while ((line = r.readLine()) != null) {
                lineNumber++;
                String[] p = line.split(",", -1);
                if (p.length != 4) {
                    throw new SettlementException(f + " line " + lineNumber + ": expected 4 fields but found " + p.length);
                }
                long fare;
                try {
                    fare = Long.parseLong(p[3]);
                } catch (NumberFormatException e) {
                    throw new SettlementException(f + " line " + lineNumber + ": fare is not a whole number: " + p[3], e);
                }
                TripType type;
                try {
                    type = TripType.valueOf(p[2]);
                } catch (IllegalArgumentException e) {
                    // Don't skip a type we don't know: that's how totals go quietly wrong.
                    throw new SettlementException(f + " line " + lineNumber + ": unknown trip type: " + p[2], e);
                }
                Trip trip = new Trip(p[0], p[1], type, fare);
                totals.merge(trip.driverId(), driverShare(trip), Long::sum); // merge does the read, add and write in one go, so no other thread can sneak in between
                if (type == TripType.POOL) {
                    poolFares.addAndGet(fare); // one atomic add, so two threads can't overwrite each other's fares
                    addWarning("Pool trip " + trip.tripId() + " for " + trip.driverId() + ": fare " + fare
                            + ", driver share " + POOL_DRIVER_SHARE_PERCENT + "%");
                }
            }
        } catch (IOException e) {
            throw new SettlementException("could not read " + f + ": " + e.getMessage(), e);
        }
    }

    // How much of each fare the driver keeps.
    static final int STANDARD_DRIVER_SHARE_PERCENT = 80;
    static final int POOL_DRIVER_SHARE_PERCENT = 70;
    private static final int WHOLE_PERCENT = 100;

    // The driver's cut of one trip, in pesewas, rounded down per trip like the original.
    // This is a switch expression on purpose: add DELIVERY to TripType and this won't
    // compile until someone decides what delivery drivers keep.
    static long driverShare(Trip trip) {
        int percent = switch (trip.type()) {
            case STANDARD -> STANDARD_DRIVER_SHARE_PERCENT;
            case POOL -> POOL_DRIVER_SHARE_PERCENT;
        };
        return trip.farePesewas() * percent / WHOLE_PERCENT;
    }

    void addWarning(String msg) {
        warnings.add(msg); // a set already ignores duplicates, and does the check-and-add safely in one step
    }

    long tally(int threads) throws SettlementException, InterruptedException {
        totals.clear(); poolFares.set(0); warnings.clear();
        List<Path> files;
        try {
            files = listData();
        } catch (IOException e) {
            throw new SettlementException("could not list the trip logs in " + DATA + ": " + e.getMessage(), e);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            // Hand out every file first so they all run in parallel, then go back and check each one.
            List<Future<?>> results = new ArrayList<>();
            for (Path f : files) results.add(pool.submit(() -> { processFile(f); return null; }));
            long deadline = System.nanoTime() + SETTLEMENT_TIMEOUT.toNanos();
            for (Future<?> result : results) {
                // Wait for this file, but never past the deadline. If the file failed, this throws.
                result.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof SettlementException failure) throw failure;
            throw new SettlementException("a worker failed unexpectedly: " + e.getCause(), e.getCause());
        } catch (TimeoutException e) {
            throw new SettlementException("settlement did not finish within the time limit ("
                    + SETTLEMENT_TIMEOUT.toMillis() + " ms)", e);
        } finally {
            stopPool(pool);
        }
        long grand = 0;
        for (long v : totals.values()) grand += v;
        return grand;
    }

    // Cancels whatever is still queued or running, then waits a little for it to stop.
    // When everything succeeded there's nothing left, so this returns straight away.
    static void stopPool(ExecutorService pool) {
        pool.shutdownNow(); // stops queued files and interrupts running ones, but doesn't wait for them
        try {
            if (!pool.awaitTermination(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                System.err.println("warning: some trip files were still being read "
                        + SHUTDOWN_GRACE.toSeconds() + " s after the settlement was stopped");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // we can't rethrow here, so put the interrupt flag back for whoever called us
        }
    }

    void runOnce() throws SettlementException, InterruptedException {
        long grand = tally(8);
        System.out.println("Earnings per driver (pesewas):");
        new TreeMap<>(totals).forEach((k, v) -> System.out.println("  " + k + ": " + v));
        System.out.println("Pool fares collected: " + poolFares.get() + " (" + warnings.size() + " pool trips)");
        System.out.println("Total paid to drivers: " + grand);
    }

    static BufferedReader openLog(Path f) throws IOException {
        READERS_OPENED.incrementAndGet();
        return new BufferedReader(new FileReader(f.toFile())) {
            @Override public void close() throws IOException {
                READERS_CLOSED.incrementAndGet();
                super.close();
            }
        };
    }

    static List<Path> listData() throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) out.add(p);
        }
        out.sort(Comparator.naturalOrder());
        return out;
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
        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);
        int wrong = 0, crashedRuns = 0, shown = 0;
        for (int i = 0; i < runs; i++) {
            int before = crashedWorkers.get();
            BatchTally job = new BatchTally();
            long grand = 0;
            String failure = null;
            try {
                grand = job.tally(threads);
            } catch (SettlementException ex) {
                // Failures come back through the Future now, not the uncaught-exception handler,
                // so we have to count them here or the harness would never see them.
                failure = ex.getMessage();
            }
            boolean failed = failure != null;
            boolean crashed = failed || crashedWorkers.get() > before;
            boolean bad = failed || grand != expGrand || job.poolFares.get() != expScalar || job.warnings.size() != expWarnings;
            if (crashed) crashedRuns++;
            if (bad) wrong++;
            if (failed && shown++ < 10) {
                System.out.println("run " + i + ": settlement failed, a worker thread crashed: " + failure);
            } else if ((crashed || bad) && shown++ < 10) {
                System.out.println("run " + i + ": grand " + grand + " (expected " + expGrand + "), pool fares "
                        + job.poolFares.get() + " (expected " + expScalar + "), pool settlement notes " + job.warnings.size()
                        + " (expected " + expWarnings + ")" + (crashed ? ", a worker thread crashed" : ""));
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + READERS_OPENED.get() + ", closed: " + READERS_CLOSED.get());
    }
}
