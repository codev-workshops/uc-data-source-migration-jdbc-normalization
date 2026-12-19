package com.workshop.loanservice.service;

import java.util.Arrays;
import java.util.Locale;

/**
 * Which data source serves API reads.
 */
public enum ReadMode {
    /** Read the modern normalized tables. */
    MODERN,
    /** Read the legacy CDW_* tables with the original parsing logic. */
    LEGACY,
    /** Serve legacy, also read modern, and record any difference. */
    SHADOW;

    /** Case-insensitive parse; throws {@link IllegalArgumentException} listing the valid values. */
    public static ReadMode parse(String value) {
        if (value != null) {
            String normalized = value.trim().toUpperCase(Locale.ROOT);
            for (ReadMode mode : values()) {
                if (mode.name().equals(normalized)) {
                    return mode;
                }
            }
        }
        throw new IllegalArgumentException("Unknown read mode '" + value + "'; expected one of "
                + Arrays.toString(values()).toLowerCase(Locale.ROOT));
    }
}
