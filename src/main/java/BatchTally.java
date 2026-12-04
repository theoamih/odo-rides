import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.tools.DataGenerator;
import com.odorides.tools.ExpectedAnswers;
import com.odorides.tools.StressHarness;
import com.odorides.tools.StressHarness.BadRun;
import com.odorides.tools.StressHarness.Crashed;
import com.odorides.tools.StressHarness.WrongDriver;
import com.odorides.tools.StressHarness.WrongNumbers;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Collectors;

// Odo Rides: daily driver settlement.
// This is the command line, and the only place that prints anything:
//   run       settle the day's trip logs and print what each driver earned
//   stress    settle them many times and check every result
//   generate  make the sample data and its expected answers
// It stays in the default package so the original commands (java -cp target/classes BatchTally ...)
// still work unchanged.
public class BatchTally {

    private static final Path DATA = Path.of("data");

    // How many files are settled at once in a normal run.
    private static final int RUN_THREADS = 8;

    // What "stress" does when you don't say: 200 runs on 16 threads, as in the original.
    private static final int DEFAULT_STRESS_RUNS = 200;
    private static final int DEFAULT_STRESS_THREADS = 16;

    // A stress test can have hundreds of bad runs. Printing the first few in full is enough.
    private static final int BAD_RUNS_SHOWN = 10;

    // One minute by default. You can shorten it with -Dsettlement.timeout.ms=... to test the timeout.
    private static final Duration SETTLEMENT_TIMEOUT = Duration.ofMillis(
            Long.getLong("settlement.timeout.ms", SettlementCoordinator.DEFAULT_TIMEOUT.toMillis()));

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "run";
        SettlementCoordinator coordinator = new SettlementCoordinator(SETTLEMENT_TIMEOUT);

        switch (command) {
            case "generate" -> printGenerated(DataGenerator.generate(DATA));
            case "stress" -> printStressResult(StressHarness.run(DATA,
                    numberArg(args, 1, DEFAULT_STRESS_RUNS),
                    numberArg(args, 2, DEFAULT_STRESS_THREADS),
                    coordinator));
            default -> {
                try {
                    printReport(coordinator.settle(DATA, RUN_THREADS));
                } catch (SettlementException e) {
                    System.err.println("Settlement failed, no earnings reported: " + e.getMessage());
                    System.exit(1);
                }
            }
        }
    }

    private static int numberArg(String[] args, int position, int fallback) {
        return args.length > position ? Integer.parseInt(args[position]) : fallback;
    }

    private static void printReport(Settlement day) {
        System.out.println("Earnings per driver (pesewas):");
        new TreeMap<>(day.earningsByDriver()).forEach((driver, amount) ->
                System.out.println("  " + driver + ": " + amount));
        System.out.println("Pool fares collected: " + day.poolFares() + " (" + day.poolNotes().size() + " pool trips)");
        System.out.println("Total paid to drivers: " + day.totalEarnings());
    }

    private static void printGenerated(ExpectedAnswers expected) {
        System.out.println("Generated " + DataGenerator.FILES + " files. Expected: grand total " + expected.earnings()
                + ", pool fares " + expected.poolFares() + ", " + expected.poolNotes() + " pool settlement notes.");
    }

    // The lines match the original harness, so before-and-after evidence lines up.
    private static void printStressResult(StressHarness.Result result) {
        result.badRuns().stream()
                .limit(BAD_RUNS_SHOWN)
                .forEach(bad -> System.out.println(describe(bad, result.expected())));

        System.out.println("--- " + result.runs() + " runs on " + result.threads() + " threads: "
                + result.wrong() + " wrong, " + result.crashed() + " with a crashed worker, "
                + result.correct() + " correct");
        System.out.println("--- runs where a driver's own total was wrong: " + result.withWrongDriver());
        System.out.println("--- log readers opened: " + result.readersOpened() + ", closed: " + result.readersClosed());
    }

    private static String describe(BadRun bad, ExpectedAnswers expected) {
        return switch (bad) {
            case Crashed crashed -> "run " + crashed.run() + ": settlement failed, a worker thread crashed: "
                    + crashed.reason();
            case WrongNumbers wrong -> "run " + wrong.run()
                    + ": grand " + wrong.earnings() + " (expected " + expected.earnings()
                    + "), pool fares " + wrong.poolFares() + " (expected " + expected.poolFares()
                    + "), pool settlement notes " + wrong.poolNotes() + " (expected " + expected.poolNotes() + ")"
                    + describeDrivers(wrong.wrongDrivers());
        };
    }

    private static String describeDrivers(List<WrongDriver> drivers) {
        if (drivers.isEmpty()) {
            return "";
        }
        return ", wrong drivers: " + drivers.stream()
                .map(d -> d.driver() + " got " + d.got() + " (expected " + d.expected() + ")")
                .collect(Collectors.joining(", "));
    }
}
