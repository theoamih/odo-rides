package com.odorides.triplog;

import com.odorides.trip.Trip;
import com.odorides.trip.TripType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TripLogsTest {

    @TempDir
    Path folder;

    private Path log(String name, String... lines) throws IOException {
        return Files.write(folder.resolve(name), List.of(lines));
    }

    @Test
    void readsEveryLineIntoATrip() throws IOException {
        Path file = log("trips.log", "DRIVER_01,T001-01,STANDARD,1500", "DRIVER_02,T001-02,POOL,3471");

        assertEquals(List.of(
                new Trip("DRIVER_01", "T001-01", TripType.STANDARD, 1500),
                new Trip("DRIVER_02", "T001-02", TripType.POOL, 3471)), TripLogs.read(file));
    }

    @Test
    void listsOnlyLogFilesInNameOrder() throws IOException {
        log("b.log");
        log("a.log");
        log("notes.txt");

        assertEquals(List.of(folder.resolve("a.log"), folder.resolve("b.log")), TripLogs.list(folder));
    }

    @Test
    void aMissingFieldStopsWithTheFileAndLine() throws IOException {
        Path file = log("trips.log", "DRIVER_01,T001-01,STANDARD,1500", "DRIVER_01,T001-02,1500");

        assertProblem(file, "line 2: expected 4 fields but found 3");
    }

    @Test
    void aFareThatIsNotANumberStops() throws IOException {
        assertProblem(log("trips.log", "DRIVER_01,T001-01,STANDARD,abc"), "line 1: fare is not a whole number: abc");
    }

    @Test
    void aTripTypeWeDontKnowStopsInsteadOfBeingSkipped() throws IOException {
        assertProblem(log("trips.log", "DRIVER_01,T001-01,DELIVERY,1500"), "line 1: unknown trip type: DELIVERY");
    }

    @Test
    void aNegativeFareStops() throws IOException {
        assertProblem(log("trips.log", "DRIVER_01,T001-01,STANDARD,-1500"), "line 1: fare is negative: -1500");
    }

    @Test
    void theReaderIsClosedEvenWhenALineIsBad() throws IOException {
        Path file = log("trips.log", "DRIVER_01,T001-01,STANDARD,1500", "rubbish");
        TripLogs.resetReaderCounts();

        assertThrows(TripLogs.MalformedLineException.class, () -> TripLogs.read(file));

        assertEquals(1, TripLogs.readersOpened());
        assertEquals(1, TripLogs.readersClosed());
    }

    @Test
    void aFileThatCannotBeOpenedIsNotCountedAsOpened() {
        TripLogs.resetReaderCounts();

        assertThrows(IOException.class, () -> TripLogs.read(folder.resolve("missing.log")));

        assertEquals(0, TripLogs.readersOpened());
        assertEquals(0, TripLogs.readersClosed());
    }

    private static void assertProblem(Path file, String expectedEnding) {
        TripLogs.MalformedLineException e = assertThrows(TripLogs.MalformedLineException.class, () -> TripLogs.read(file));
        assertTrue(e.getMessage().startsWith(file.toString()), e.getMessage());
        assertTrue(e.getMessage().endsWith(expectedEnding), e.getMessage());
    }
}
