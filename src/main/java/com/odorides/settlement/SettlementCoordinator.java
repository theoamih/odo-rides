package com.odorides.settlement;

import com.odorides.triplog.TripLogs;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Settles a day's trip logs in parallel.
 *
 * <p>Each file is settled on its own by one worker, which hands back a finished Settlement.
 * The workers never share anything they change, and this class adds their results together
 * on one thread at the end, so there's nothing for them to race on.
 */
public final class SettlementCoordinator {

    /** One minute, the same limit the original job had. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(1);

    // Once we've cancelled, how long we give files that are mid-read to finish up.
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(5);

    private static final System.Logger LOG = System.getLogger(SettlementCoordinator.class.getName());

    private final Duration timeout;

    /** @param timeout if the whole settlement takes longer than this, we give up and report nothing */
    public SettlementCoordinator(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("the time limit must be more than zero, not " + timeout.toMillis() + " ms");
        }
        this.timeout = timeout;
    }

    /**
     * Settles every trip log in the folder.
     *
     * @throws SettlementException if there are no logs, any file can't be read or has a bad line,
     *         or time runs out; nothing partial is ever returned
     */
    public Settlement settle(Path folder, int threads) throws SettlementException, InterruptedException {
        // The clock starts now, so finding the files and handing them out count against the limit too.
        long deadline = System.nanoTime() + timeout.toNanos();

        List<Path> files;
        try {
            files = TripLogs.list(folder);
        } catch (IOException e) {
            throw new SettlementException("could not list the trip logs in " + folder + ": " + e.getMessage(), e);
        }
        if (files.isEmpty()) {
            // A missing day of logs must not look like a day where nobody drove.
            throw new SettlementException("no trip logs found in " + folder);
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            // Hand out every file first so they all run in parallel, then go back and collect each one.
            List<Future<Settlement>> results = new ArrayList<>();
            for (Path file : files) {
                results.add(pool.submit(() -> settleFile(file)));
            }

            List<Settlement> perFile = new ArrayList<>();
            for (Future<Settlement> result : results) {
                // Wait for this file, but never past the deadline. If the file failed, this throws.
                perFile.add(result.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS));
            }
            return Settlement.combine(perFile);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof SettlementException failure) {
                throw failure;
            }
            // Only an Error (such as running out of memory) gets here; settleFile wraps everything else.
            throw new WorkerCrashedException("a worker failed unexpectedly: " + e.getCause(), e.getCause());
        } catch (ArithmeticException e) {
            throw new SettlementException("the day's totals are too big to add up safely", e);
        } catch (TimeoutException e) {
            throw new SettlementException("settlement did not finish within the time limit ("
                    + timeout.toMillis() + " ms)", e);
        } finally {
            stopPool(pool);
        }
    }

    private static Settlement settleFile(Path file) throws SettlementException {
        try {
            return Settlement.of(TripLogs.read(file));
        } catch (TripLogs.MalformedLineException e) {
            throw new SettlementException(e.getMessage(), e);
        } catch (IOException e) {
            throw new SettlementException("could not read " + file + ": " + e.getMessage(), e);
        } catch (ArithmeticException e) {
            throw new SettlementException(file + ": the amounts are too big to add up safely", e);
        } catch (RuntimeException e) {
            // Anything else is a bug on our side. Say which file it happened on.
            throw new WorkerCrashedException("a worker crashed while settling " + file + ": " + e, e);
        }
    }

    // Cancels whatever is still queued or running, then waits a little for it to stop.
    // When everything succeeded there's nothing left, so this returns straight away.
    private static void stopPool(ExecutorService pool) {
        pool.shutdownNow(); // stops queued files and interrupts running ones, but doesn't wait for them
        try {
            if (!pool.awaitTermination(SHUTDOWN_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                LOG.log(System.Logger.Level.WARNING, "some trip files were still being read "
                        + SHUTDOWN_GRACE.toSeconds() + " s after the settlement was stopped");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // we can't rethrow here, so put the interrupt flag back for whoever called us
        }
    }
}
