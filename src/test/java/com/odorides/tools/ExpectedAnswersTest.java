package com.odorides.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExpectedAnswersTest {

    @TempDir
    Path folder;

    private final ExpectedAnswers answers = new ExpectedAnswers(1500, 1000,
            Set.of("Pool trip T001-02 for DRIVER_02: fare 1000, driver share 70%"),
            Map.of("DRIVER_01", 800L, "DRIVER_02", 700L));

    @Test
    void whatIsSavedComesBackTheSame() throws IOException {
        answers.saveTo(folder);

        assertEquals(answers, ExpectedAnswers.loadFrom(folder));
    }

    @Test
    void keepsTheOriginalOneLineFormatForTheTotals() throws IOException {
        answers.saveTo(folder);

        assertEquals("1500,1000,1\n", Files.readString(folder.resolve("EXPECTED.txt")));
    }

    @Test
    void aBadDriverLineGivesTheFileAndLine() throws IOException {
        answers.saveTo(folder);
        Path file = folder.resolve("EXPECTED_BY_DRIVER.txt");
        Files.writeString(file, "DRIVER_13\n", StandardOpenOption.APPEND);

        IOException e = assertThrows(IOException.class, () -> ExpectedAnswers.loadFrom(folder));

        assertEquals(file + " line 3: expected DRIVER,amount but found DRIVER_13", e.getMessage());
    }

    @Test
    void aBadTotalGivesTheFileAndLine() throws IOException {
        answers.saveTo(folder);
        Path file = folder.resolve("EXPECTED.txt");
        Files.writeString(file, "abc,1000,1\n");

        IOException e = assertThrows(IOException.class, () -> ExpectedAnswers.loadFrom(folder));

        assertEquals(file + " line 1: not a whole number: abc", e.getMessage());
    }

    @Test
    void aMissingFileSaysToRunGenerate() {
        IOException e = assertThrows(IOException.class, () -> ExpectedAnswers.loadFrom(folder));

        assertEquals(folder.resolve("EXPECTED.txt") + " is missing. Run \"generate\" to make it.", e.getMessage());
    }
}
