import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.tools.DataGenerator;
import com.odorides.tools.ExpectedAnswers;
import com.odorides.tools.StressHarness;
import com.odorides.tools.StressResult;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.TreeMap;

// Odo Rides: daily driver settlement.
// This is the command line, and the only place that prints anything:
//   run       settle the day's trip logs and print what each driver earned
//   stress    settle them many times and check every result
//   generate  make the sample data and its expected answers
// It stays in the default package so the original commands (java -cp target/classes BatchTally ...)
// still work unchanged.
//
// Exit codes: 0 when everything worked, 1 when the job failed (or a stress check failed),
// 2 when the command itself was wrong.
public class BatchTally {

    private static final Path DATA = Path.of("data");

    // How many files are settled at once in a normal run.
    private static final int RUN_THREADS = 8;

    // What "stress" does when you don't say: 200 runs on 16 threads, as in the original.
    private static final int DEFAULT_STRESS_RUNS = 200;
    private static final int DEFAULT_STRESS_THREADS = 16;

    // A stress test can have hundreds of bad runs. Printing the first few in full is enough.
    private static final int BAD_RUNS_SHOWN = 10;

    private static final String USAGE = "Usage: java -cp target/classes BatchTally [run | stress [runs] [threads] | generate]";

    public static void main(String[] args) {
        String command = args.length > 0 ? args[0] : "run";

        // Read the command line first. Anything wrong here is a typing mistake, so show the usage.
        int runs;
        int threads;
        SettlementCoordinator coordinator;
        try {
            allowArguments(args, switch (command) {
                case "run", "generate" -> 0;
                case "stress" -> 2;
                default -> throw new IllegalArgumentException("unknown command: " + command);
            });
            runs = positiveNumberArg(args, 1, "runs", DEFAULT_STRESS_RUNS);
            threads = positiveNumberArg(args, 2, "threads", DEFAULT_STRESS_THREADS);
            coordinator = coordinator();
        } catch (IllegalArgumentException e) {
            System.exit(usageError(e.getMessage()));
            return;
        }

        // Then do the work. Anything wrong from here on means the job failed.
        int exitCode;
        try {
            exitCode = switch (command) {
                case "run" -> run(coordinator);
                case "stress" -> stress(runs, threads, coordinator);
                default -> generate();
            };
        } catch (SettlementException e) {
            System.err.println("Settlement failed, no earnings reported: " + e.getMessage());
            exitCode = 1;
        } catch (IOException e) {
            System.err.println("Could not use the data folder: " + e.getMessage());
            exitCode = 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Stopped before finishing.");
            exitCode = 1;
        }

        System.exit(exitCode);
    }

    private static int run(SettlementCoordinator coordinator) throws SettlementException, InterruptedException {
        printReport(coordinator.settle(DATA, RUN_THREADS));
        return 0;
    }

    private static int stress(int runs, int threads, SettlementCoordinator coordinator)
            throws IOException, InterruptedException {
        StressResult result = StressHarness.run(DATA, runs, threads, coordinator);
        printStressResult(result);
        return result.passed() ? 0 : 1;
    }

    private static int generate() throws IOException {
        printGenerated(DataGenerator.generate(DATA));
        return 0;
    }

    private static int usageError(String problem) {
        System.err.println(problem);
        System.err.println(USAGE);
        return 2;
    }

    // One minute by default. You can shorten it with -Dsettlement.timeout.ms=... to test the timeout.
    // A value that isn't a number is an error, not a quiet fall back to one minute.
    private static SettlementCoordinator coordinator() {
        String value = System.getProperty("settlement.timeout.ms");
        if (value == null) {
            return new SettlementCoordinator(SettlementCoordinator.DEFAULT_TIMEOUT);
        }
        try {
            return new SettlementCoordinator(Duration.ofMillis(Long.parseLong(value)));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("settlement.timeout.ms must be a whole number of milliseconds, not " + value);
        }
    }

    // args[0] is the command itself, so a command that takes 2 arguments allows 3 in all.
    private static void allowArguments(String[] args, int most) {
        if (args.length > most + 1) {
            throw new IllegalArgumentException("too many arguments for " + args[0] + ": "
                    + String.join(" ", Arrays.copyOfRange(args, most + 1, args.length)));
        }
    }

    private static int positiveNumberArg(String[] args, int position, String name, int fallback) {
        if (args.length <= position) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(args[position]);
            if (value > 0) {
                return value;
            }
        } catch (NumberFormatException e) {
            // falls through to the error below
        }
        throw new IllegalArgumentException(name + " must be a whole number above zero, not " + args[position]);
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
                + ", pool fares " + expected.poolFares() + ", " + expected.poolNotes().size() + " pool settlement notes.");
    }

    // The lines match the original harness, so before-and-after evidence lines up.
    private static void printStressResult(StressResult result) {
        result.problems().stream().limit(BAD_RUNS_SHOWN).forEach(System.out::println);
        System.out.println("--- " + result.runs() + " runs on " + result.threads() + " threads: "
                + result.wrong() + " wrong, " + result.crashed() + " with a crashed worker, "
                + result.correct() + " correct");
        System.out.println("--- runs where a driver's own total was wrong: " + result.wrongDriver());
        System.out.println("--- log readers opened: " + result.readersOpened() + ", closed: " + result.readersClosed());
    }
}
