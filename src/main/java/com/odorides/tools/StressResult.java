package com.odorides.tools;

import java.util.List;

/**
 * What a stress test found. Each bad run has one line in problems, in the order they happened.
 */
public record StressResult(int runs, int threads, int crashed, int wrongDriver, List<String> problems,
                           int readersOpened, int readersClosed) {

    public StressResult {
        problems = List.copyOf(problems);
    }

    public int wrong() {
        return problems.size();
    }

    public int correct() {
        return runs - wrong();
    }

    /** Every run was right and every log reader that was opened got closed. */
    public boolean passed() {
        return problems.isEmpty() && readersOpened == readersClosed;
    }
}
