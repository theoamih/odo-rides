package com.odorides.settlement;

/**
 * A worker thread hit an error nobody planned for, such as a bug in our own code.
 * A bad log file or running out of time is a plain SettlementException, not this.
 */
public final class WorkerCrashedException extends SettlementException {

    private static final long serialVersionUID = 1L;

    public WorkerCrashedException(String message, Throwable cause) {
        super(message, cause);
    }
}
