import com.odorides.settlement.Settlement;
import com.odorides.settlement.SettlementCoordinator;
import com.odorides.settlement.SettlementException;
import com.odorides.tools.DataGenerator;
import com.odorides.tools.StressHarness;

import java.nio.file.Path;
import java.time.Duration;
import java.util.TreeMap;

// Odo Rides: daily driver settlement.
// This is just the command line. "run" settles the day's trip logs and prints the report,
// "stress" settles them many times and checks every result, "generate" makes sample data.
// It stays in the default package so the original commands (java -cp target/classes BatchTally ...)
// still work unchanged.
public class BatchTally {

    private static final Path DATA = Path.of("data");

    // How many files are settled at once in a normal run.
    private static final int RUN_THREADS = 8;

    // What "stress" does when you don't say: 200 runs on 16 threads, as in the original.
    private static final int DEFAULT_STRESS_RUNS = 200;
    private static final int DEFAULT_STRESS_THREADS = 16;

    // One minute by default. You can shorten it with -Dsettlement.timeout.ms=... to test the timeout.
    private static final Duration SETTLEMENT_TIMEOUT = Duration.ofMillis(
            Long.getLong("settlement.timeout.ms", SettlementCoordinator.DEFAULT_TIMEOUT.toMillis()));

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "run";
        SettlementCoordinator coordinator = new SettlementCoordinator(SETTLEMENT_TIMEOUT);
        switch (command) {
            case "generate" -> DataGenerator.generate(DATA);
            case "stress" -> StressHarness.run(DATA,
                    args.length > 1 ? Integer.parseInt(args[1]) : DEFAULT_STRESS_RUNS,
                    args.length > 2 ? Integer.parseInt(args[2]) : DEFAULT_STRESS_THREADS,
                    coordinator);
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

    private static void printReport(Settlement day) {
        System.out.println("Earnings per driver (pesewas):");
        new TreeMap<>(day.earningsByDriver()).forEach((driver, amount) -> System.out.println("  " + driver + ": " + amount));
        System.out.println("Pool fares collected: " + day.poolFares() + " (" + day.poolNotes().size() + " pool trips)");
        System.out.println("Total paid to drivers: " + day.totalEarnings());
    }
}
