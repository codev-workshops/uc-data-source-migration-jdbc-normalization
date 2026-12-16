package com.workshop.loanservice.migration;

public class LegacyParseException extends RuntimeException {

    private final String columnName;
    private final String rawValue;

    public LegacyParseException(String columnName, String rawValue, String message) {
        super(message);
        this.columnName = columnName;
        this.rawValue = rawValue;
    }

    public LegacyParseException(String columnName, String rawValue, String message, Throwable cause) {
        super(message, cause);
        this.columnName = columnName;
        this.rawValue = rawValue;
    }

    public String getColumnName() {
        return columnName;
    }

    public String getRawValue() {
        return rawValue;
    }
}
