package com.odorides.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The right answers for a generated day. DataGenerator works them out and saves them,
 * and the stress test loads them to check each run.
 *
 * <p>They're saved as three small text files in the data folder:
 * <ul>
 *   <li>EXPECTED.txt: "earnings,poolFares,poolNoteCount" on one line, the original format</li>
 *   <li>EXPECTED_BY_DRIVER.txt: one "DRIVER_01,2603875" line per driver</li>
 *   <li>EXPECTED_POOL_NOTES.txt: every pool note, one per line</li>
 * </ul>
 */
public record ExpectedAnswers(long earnings, long poolFares, Set<String> poolNotes,
                              Map<String, Long> earningsByDriver) {

    private static final String TOTALS_FILE = "EXPECTED.txt";
    private static final String BY_DRIVER_FILE = "EXPECTED_BY_DRIVER.txt";
    private static final String POOL_NOTES_FILE = "EXPECTED_POOL_NOTES.txt";

    public ExpectedAnswers {
        poolNotes = Set.copyOf(poolNotes);
        earningsByDriver = Map.copyOf(earningsByDriver);
    }

    void saveTo(Path folder) throws IOException {
        Files.writeString(folder.resolve(TOTALS_FILE), earnings + "," + poolFares + "," + poolNotes.size() + "\n");

        StringBuilder byDriver = new StringBuilder();
        new TreeMap<>(earningsByDriver).forEach((driver, amount) ->
                byDriver.append(driver).append(',').append(amount).append('\n'));
        Files.writeString(folder.resolve(BY_DRIVER_FILE), byDriver.toString());

        StringBuilder notes = new StringBuilder();
        new TreeSet<>(poolNotes).forEach(note -> notes.append(note).append('\n'));
        Files.writeString(folder.resolve(POOL_NOTES_FILE), notes.toString());
    }

    static ExpectedAnswers loadFrom(Path folder) throws IOException {
        // The note count in EXPECTED.txt isn't read: the notes file below has the notes themselves.
        String[] totals = Files.readString(mustExist(folder.resolve(TOTALS_FILE))).trim().split(",");

        Map<String, Long> byDriver = new TreeMap<>();
        for (String line : Files.readAllLines(mustExist(folder.resolve(BY_DRIVER_FILE)))) {
            if (!line.isBlank()) {
                String[] parts = line.split(",");
                byDriver.put(parts[0], Long.parseLong(parts[1]));
            }
        }

        Set<String> notes = new HashSet<>();
        for (String line : Files.readAllLines(mustExist(folder.resolve(POOL_NOTES_FILE)))) {
            if (!line.isBlank()) {
                notes.add(line);
            }
        }

        return new ExpectedAnswers(Long.parseLong(totals[0]), Long.parseLong(totals[1]), notes, byDriver);
    }

    private static Path mustExist(Path file) throws IOException {
        if (!Files.exists(file)) {
            throw new IOException(file + " is missing. Run \"generate\" to make it.");
        }
        return file;
    }
}
