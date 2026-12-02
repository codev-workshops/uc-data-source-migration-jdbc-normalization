package com.workshop.loanservice.migration.utility;

/** A legacy value that the strict migration rules reject. {@code reason} is a stable code for the report. */
public class InvalidLegacyValueException extends RuntimeException {

    private final String reason;

    public InvalidLegacyValueException(String reason, String message) {
        super(message);
        this.reason = reason;
    }

    public String reason() {
        return reason;
    }
}
