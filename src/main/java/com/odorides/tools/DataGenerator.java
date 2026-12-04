package com.odorides.tools;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * Makes a day of sample trip logs, plus the answers the stress test checks against:
 * EXPECTED.txt holds the day's totals, and EXPECTED_BY_DRIVER.txt holds what each driver should get.
 *
 * <p>The random seed is fixed, so it makes exactly the same data every time.
 */
public final class DataGenerator {

    private static final long SEED = 42;
    private static final int FILES = 150;
    private static final int TRIPS_PER_FILE = 60;
    private static final int DRIVERS = 12;
    private static final int MIN_FARE = 1500;
    private static final int FARE_SPREAD = 6000;    // fares run from MIN_FARE up to MIN_FARE + FARE_SPREAD - 1
    private static final int ONE_IN_N_IS_POOL = 14; // roughly 1 trip in 14 is a pool trip
    private static final int FIRST_HOUR = 6;        // file names carry an hour from 06 to 20
    private static final int HOURS = 15;

    // These shares are written out again here on purpose. The expected answers have to be
    // worked out independently of the settlement code, otherwise a wrong share there would
    // end up in the expected answer too and the stress test would never catch it.
    private static final int STANDARD_DRIVER_SHARE_PERCENT = 80;
    private static final int POOL_DRIVER_SHARE_PERCENT = 70;
    private static final int WHOLE_PERCENT = 100;

    static final String EXPECTED_FILE = "EXPECTED.txt";
    static final String EXPECTED_BY_DRIVER_FILE = "EXPECTED_BY_DRIVER.txt";

    private DataGenerator() {
    }

    /** Replaces any trip logs in the folder with a fresh sample day. */
    public static void generate(Path folder) throws IOException {
        Files.createDirectories(folder);
        
        try (DirectoryStream<Path> old = Files.newDirectoryStream(folder, "*.log")) {
            for (Path file : old) {
                Files.delete(file);
            }
        }
        Random random = new Random(SEED);
        long expectedEarnings = 0;
        long expectedPoolFares = 0;
        Set<String> expectedNotes = new HashSet<>();
        Map<String, Long> expectedByDriver = new TreeMap<>(); // sorted, so the file reads in driver order
        for (int file = 0; file < FILES; file++) {
           
             StringBuilder log = new StringBuilder();
             int hour = file % HOURS + FIRST_HOUR;
            
             for (int trip = 0; trip < TRIPS_PER_FILE; trip++) {
                // Keep these random calls in this order, or the same seed gives different data.
                String driver = String.format("DRIVER_%02d", random.nextInt(DRIVERS) + 1);
                String tripId = String.format("T%03d-%02d", file + 1, trip + 1);
                long fare = MIN_FARE + random.nextInt(FARE_SPREAD);
                long share;
             
                if (random.nextInt(ONE_IN_N_IS_POOL) == 0) {
                   
                    log.append(driver).append(',').append(tripId).append(",POOL,").append(fare).append('\n');
                    share = fare * POOL_DRIVER_SHARE_PERCENT / WHOLE_PERCENT;
                    expectedPoolFares += fare;
                    expectedNotes.add("Pool trip " + tripId + " for " + driver + ": fare " + fare
                            + ", driver share " + POOL_DRIVER_SHARE_PERCENT + "%");
                } else {
                    
                    log.append(driver).append(',').append(tripId).append(",STANDARD,").append(fare).append('\n');
                    share = fare * STANDARD_DRIVER_SHARE_PERCENT / WHOLE_PERCENT;
                }
                
                expectedEarnings += share;
                expectedByDriver.merge(driver, share, Long::sum);
            }
            
            Files.writeString(folder.resolve(String.format("trips_%03d_h%02d.log", file + 1, hour)), log.toString());
        }
        
        Files.writeString(folder.resolve(EXPECTED_FILE),
                expectedEarnings + "," + expectedPoolFares + "," + expectedNotes.size() + "\n");
        StringBuilder byDriver = new StringBuilder();
        expectedByDriver.forEach((driver, amount) -> byDriver.append(driver).append(',').append(amount).append('\n'));
        Files.writeString(folder.resolve(EXPECTED_BY_DRIVER_FILE), byDriver.toString());
        
        System.out.println("Generated " + FILES + " files. Expected: grand total " + expectedEarnings
                + ", pool fares " + expectedPoolFares + ", " + expectedNotes.size() + " pool settlement notes.");
    }
}
