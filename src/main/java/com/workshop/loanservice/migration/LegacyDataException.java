package com.workshop.loanservice.migration;

/**
 * Thrown when a legacy value cannot be converted to its modern type.
 */
public class LegacyDataException extends RuntimeException {

    public LegacyDataException(String field, String value, String reason) {
        super(field + "='" + value + "': " + reason);
    }
}
