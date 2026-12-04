package com.odorides.triplog;

import com.odorides.trip.Trip;
import com.odorides.trip.TripType;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Everything that knows what a trip log looks like: where the files are, how to open
 * them, and how a line like "DRIVER_07,T030-07,POOL,3471" becomes a Trip.
 */
public final class TripLogs {

    private static final String LOG_FILE_PATTERN = "*.log";
    private static final String FIELD_SEPARATOR = ",";

    // Where each value sits on a line.
    private static final int DRIVER_ID = 0;
    private static final int TRIP_ID = 1;
    private static final int TYPE = 2;
    private static final int FARE = 3;
    private static final int FIELD_COUNT = 4;

    // Every reader we open and close, so the stress test can check none are left open.
    private static final AtomicInteger readersOpened = new AtomicInteger();
    private static final AtomicInteger readersClosed = new AtomicInteger();

    private TripLogs() {
    }

    /** A line in a trip log that doesn't make sense, with the file and line number in the message. */
    public static final class MalformedLineException extends IOException {
        private static final long serialVersionUID = 1L;

        MalformedLineException(Path file, int lineNumber, String problem, Throwable cause) {
            super(file + " line " + lineNumber + ": " + problem, cause);
        }
    }

    /** All the trip logs in a folder, in name order so every run sees them the same way. */
    public static List<Path> list(Path folder) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, LOG_FILE_PATTERN)) {
            for (Path file : stream) {
                files.add(file);
            }
        }
        files.sort(Comparator.naturalOrder());
        return files;
    }

    /**
     * Reads every trip in one log file.
     *
     * @throws MalformedLineException if any line is wrong; we stop rather than skip it
     * @throws IOException if the file can't be read at all
     */
    public static List<Trip> read(Path file) throws IOException {
        List<Trip> trips = new ArrayList<>();
        try (BufferedReader reader = open(file)) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                trips.add(parse(line, file, lineNumber));
            }
        }
        return trips;
    }

    private static Trip parse(String line, Path file, int lineNumber) throws MalformedLineException {
        // -1 keeps empty trailing fields, so "a,b,c," counts as 4 fields and gets a clear error.
        String[] fields = line.split(FIELD_SEPARATOR, -1);
        if (fields.length != FIELD_COUNT) {
            throw new MalformedLineException(file, lineNumber,
                    "expected " + FIELD_COUNT + " fields but found " + fields.length, null);
        }
        long fare;
        try {
            fare = Long.parseLong(fields[FARE]);
        } catch (NumberFormatException e) {
            throw new MalformedLineException(file, lineNumber, "fare is not a whole number: " + fields[FARE], e);
        }
        TripType type;
        try {
            type = TripType.valueOf(fields[TYPE]);
        } catch (IllegalArgumentException e) {
            // Don't skip a type we don't know: that's how totals go quietly wrong.
            throw new MalformedLineException(file, lineNumber, "unknown trip type: " + fields[TYPE], e);
        }
        return new Trip(fields[DRIVER_ID], fields[TRIP_ID], type, fare);
    }

    // Opens a log and counts it, and counts it again when it's closed.
    private static BufferedReader open(Path file) throws IOException {
        readersOpened.incrementAndGet();
        return new BufferedReader(new FileReader(file.toFile())) {
            @Override
            public void close() throws IOException {
                readersClosed.incrementAndGet();
                super.close();
            }
        };
    }

    public static int readersOpened() {
        return readersOpened.get();
    }

    public static int readersClosed() {
        return readersClosed.get();
    }

    public static void resetReaderCounts() {
        readersOpened.set(0);
        readersClosed.set(0);
    }
}
