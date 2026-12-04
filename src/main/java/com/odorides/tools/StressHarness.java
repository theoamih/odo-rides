package com.odorides.tools;

import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.triplog.TripLogs;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Settles the same day over and over and checks every run against the expected answers,
 * so problems that only show up now and then get a chance to appear.
 */
public final class StressHarness {

    /** A run that didn't give the right answer. */
    public sealed interface BadRun permits Crashed, WrongNumbers {
        int run();
    }

    /** The settlement failed, so there was no result at all. */
    public record Crashed(int run, String reason) implements BadRun {
    }

    /** The settlement finished, but something didn't match. Drivers who were right aren't listed. */
    public record WrongNumbers(int run, long earnings, long poolFares, int poolNotes,
                               List<WrongDriver> wrongDrivers) implements BadRun {
    }

    public record WrongDriver(String driver, long got, long expected) {
    }

    /** Everything one stress test found. */
    public record Result(int runs, int threads, ExpectedAnswers expected, List<BadRun> badRuns,
                         int readersOpened, int readersClosed) {

        public int wrong() {
            return badRuns.size();
        }

        public int correct() {
            return runs - wrong();
        }

        public long crashed() {
            return badRuns.stream().filter(bad -> bad instanceof Crashed).count();
        }

        public long withWrongDriver() {
            return badRuns.stream()
                    .filter(bad -> bad instanceof WrongNumbers wrong && !wrong.wrongDrivers().isEmpty())
                    .count();
        }
    }

    private StressHarness() {
    }

    public static Result run(Path folder, int runs, int threads, SettlementCoordinator coordinator)
            throws IOException, InterruptedException {
        ExpectedAnswers expected = ExpectedAnswers.loadFrom(folder);
        TripLogs.resetReaderCounts();

        List<BadRun> badRuns = new ArrayList<>();
        for (int run = 0; run < runs; run++) {
            try {
                Settlement day = coordinator.settle(folder, threads);
                List<WrongDriver> wrongDrivers = wrongDrivers(day.earningsByDriver(), expected.earningsByDriver());
                boolean right = day.totalEarnings() == expected.earnings()
                        && day.poolFares() == expected.poolFares()
                        && day.poolNotes().size() == expected.poolNotes()
                        && wrongDrivers.isEmpty();
                if (!right) {
                    badRuns.add(new WrongNumbers(run, day.totalEarnings(), day.poolFares(),
                            day.poolNotes().size(), wrongDrivers));
                }
            } catch (SettlementException e) {
                badRuns.add(new Crashed(run, e.getMessage()));
            }
        }

        return new Result(runs, threads, expected, badRuns, TripLogs.readersOpened(), TripLogs.readersClosed());
    }

    // A driver missing from either side counts as having 0.
    private static List<WrongDriver> wrongDrivers(Map<String, Long> actual, Map<String, Long> expected) {
        Set<String> everyone = new TreeSet<>(expected.keySet());
        everyone.addAll(actual.keySet());

        List<WrongDriver> wrong = new ArrayList<>();
        for (String driver : everyone) {
            long got = actual.getOrDefault(driver, 0L);
            long want = expected.getOrDefault(driver, 0L);
            if (got != want) {
                wrong.add(new WrongDriver(driver, got, want));
            }
        }
        return wrong;
    }
}
