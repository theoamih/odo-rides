package com.odorides.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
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
        Path totalsFile = mustExist(folder.resolve(TOTALS_FILE));
        String[] totals = Files.readString(totalsFile).trim().split(",");
        if (totals.length != 3) {
            throw badLine(totalsFile, 1, "expected earnings,poolFares,poolNoteCount");
        }
        long earnings = wholeNumber(totals[0], totalsFile, 1);
        long poolFares = wholeNumber(totals[1], totalsFile, 1);

        Path byDriverFile = mustExist(folder.resolve(BY_DRIVER_FILE));
        Map<String, Long> byDriver = new TreeMap<>();
        List<String> driverLines = Files.readAllLines(byDriverFile);
        for (int i = 0; i < driverLines.size(); i++) {
            String line = driverLines.get(i);
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split(",");
            if (parts.length != 2) {
                throw badLine(byDriverFile, i + 1, "expected DRIVER,amount but found " + line);
            }
            byDriver.put(parts[0], wholeNumber(parts[1], byDriverFile, i + 1));
        }

        Set<String> notes = new HashSet<>();
        for (String line : Files.readAllLines(mustExist(folder.resolve(POOL_NOTES_FILE)))) {
            if (!line.isBlank()) {
                notes.add(line);
            }
        }

        return new ExpectedAnswers(earnings, poolFares, notes, byDriver);
    }

    private static long wholeNumber(String text, Path file, int lineNumber) throws IOException {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            throw badLine(file, lineNumber, "not a whole number: " + text);
        }
    }

    private static IOException badLine(Path file, int lineNumber, String problem) {
        return new IOException(file + " line " + lineNumber + ": " + problem);
    }

    private static Path mustExist(Path file) throws IOException {
        if (!Files.exists(file)) {
            throw new IOException(file + " is missing. Run \"generate\" to make it.");
        }
        return file;
    }
}
