package com.odorides.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * The right answers for a generated day. DataGenerator works them out and saves them,
 * and the stress test loads them to check each run.
 *
 * <p>They're saved as two small text files in the data folder:
 * EXPECTED.txt holds "earnings,poolFares,poolNotes" on one line, and
 * EXPECTED_BY_DRIVER.txt holds one "DRIVER_01,2603875" line per driver.
 */
public record ExpectedAnswers(long earnings, long poolFares, int poolNotes, Map<String, Long> earningsByDriver) {

    private static final String TOTALS_FILE = "EXPECTED.txt";
    private static final String BY_DRIVER_FILE = "EXPECTED_BY_DRIVER.txt";

    public ExpectedAnswers {
        earningsByDriver = Map.copyOf(earningsByDriver);
    }

    void saveTo(Path folder) throws IOException {
        Files.writeString(folder.resolve(TOTALS_FILE), earnings + "," + poolFares + "," + poolNotes + "\n");

        StringBuilder byDriver = new StringBuilder();
        new TreeMap<>(earningsByDriver).forEach((driver, amount) ->
                byDriver.append(driver).append(',').append(amount).append('\n'));
        Files.writeString(folder.resolve(BY_DRIVER_FILE), byDriver.toString());
    }

    static ExpectedAnswers loadFrom(Path folder) throws IOException {
        String[] totals = Files.readString(mustExist(folder.resolve(TOTALS_FILE))).trim().split(",");

        Map<String, Long> byDriver = new TreeMap<>();
        for (String line : Files.readAllLines(mustExist(folder.resolve(BY_DRIVER_FILE)))) {
            if (!line.isBlank()) {
                String[] parts = line.split(",");
                byDriver.put(parts[0], Long.parseLong(parts[1]));
            }
        }

        return new ExpectedAnswers(Long.parseLong(totals[0]), Long.parseLong(totals[1]),
                Integer.parseInt(totals[2]), byDriver);
    }

    private static Path mustExist(Path file) throws IOException {
        if (!Files.exists(file)) {
            throw new IOException(file + " is missing. Run \"generate\" to make it.");
        }
        return file;
    }
}
