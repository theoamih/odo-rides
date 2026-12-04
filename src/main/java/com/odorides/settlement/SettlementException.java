package com.odorides.settlement;

/** The day couldn't be settled properly, so we report nothing rather than a partial total. */
public class SettlementException extends Exception {

    private static final long serialVersionUID = 1L;

    public SettlementException(String message) {
        super(message);
    }

    public SettlementException(String message, Throwable cause) {
        super(message, cause);
    }
}
