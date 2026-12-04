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
        int exitCode;

        try {
            exitCode = switch (command) {
                case "run" -> run();
                case "stress" -> stress(args);
                case "generate" -> generate();
                default -> usageError("unknown command: " + command);
            };
        } catch (IllegalArgumentException e) {
            // A bad number on the command line, or a bad -Dsettlement.timeout.ms
            exitCode = usageError(e.getMessage());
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

    private static int run() throws InterruptedException {
        try {
            printReport(coordinator().settle(DATA, RUN_THREADS));
            return 0;
        } catch (SettlementException e) {
            System.err.println("Settlement failed, no earnings reported: " + e.getMessage());
            return 1;
        }
    }

    private static int stress(String[] args) throws IOException, InterruptedException {
        int runs = positiveNumberArg(args, 1, "runs", DEFAULT_STRESS_RUNS);
        int threads = positiveNumberArg(args, 2, "threads", DEFAULT_STRESS_THREADS);

        StressResult result = StressHarness.run(DATA, runs, threads, coordinator());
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
    private static SettlementCoordinator coordinator() {
        long timeoutMs = Long.getLong("settlement.timeout.ms", SettlementCoordinator.DEFAULT_TIMEOUT.toMillis());
        return new SettlementCoordinator(Duration.ofMillis(timeoutMs));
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
