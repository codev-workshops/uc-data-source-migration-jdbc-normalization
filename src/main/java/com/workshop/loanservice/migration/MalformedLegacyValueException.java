package com.workshop.loanservice.migration;

/**
 * Raised when a legacy CDW value cannot be converted to its modern type,
 * or when a value required by the modern schema is missing.
 */
public class MalformedLegacyValueException extends RuntimeException {

    public MalformedLegacyValueException(String column, String value, String reason) {
        super(column + "='" + value + "': " + reason);
    }
}
