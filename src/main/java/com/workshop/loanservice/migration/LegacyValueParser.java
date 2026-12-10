package com.workshop.loanservice.migration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;

/**
 * Converts legacy CDW string values into typed values, following data/mappings/column_mappings.md.
 * Blank values become {@code null}; malformed values raise {@link IllegalArgumentException}.
 */
public final class LegacyValueParser {

    public static final DateTimeFormatter LEGACY_DATE =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static final Map<String, String> BORROWER_STATUS = Map.of(
            "ACT", "ACTIVE",
            "INA", "INACTIVE");

    private static final Map<String, Boolean> PRODUCT_ACTIVE = Map.of(
            "ACT", Boolean.TRUE,
            "INA", Boolean.FALSE);

    private static final Map<String, String> LOAN_STATUS = Map.of(
            "ACT", "ACTIVE",
            "CLO", "CLOSED",
            "DFT", "DEFAULT",
            "FRB", "FORBEARANCE");

    private static final Map<String, String> PROPERTY_TYPE = Map.of(
            "SFR", "Single Family Residence",
            "CND", "Condominium",
            "MFR", "Multi-Family Residence",
            "TWN", "Townhouse");

    private static final Map<String, String> PAYMENT_TYPE = Map.of(
            "REG", "REGULAR",
            "EXT", "EXTRA",
            "PRT", "PARTIAL",
            "PRE", "PREPAYMENT");

    private static final Map<String, String> PAYMENT_STATUS = Map.of(
            "PST", "POSTED",
            "REV", "REVERSED",
            "NSF", "NSF",
            "PND", "PENDING");

    private LegacyValueParser() {
    }

    public static String text(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static LocalDate date(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        try {
            return LocalDate.parse(v, LEGACY_DATE);
        } catch (DateTimeParseException e) {
            throw malformed(column, value, "expected MM/DD/YYYY");
        }
    }

    public static LocalDateTime timestamp(String column, String value) {
        LocalDate d = date(column, value);
        return d == null ? null : d.atStartOfDay();
    }

    public static BigDecimal amount(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        try {
            return new BigDecimal(v.replace(",", ""));
        } catch (NumberFormatException e) {
            throw malformed(column, value, "expected numeric amount");
        }
    }

    public static Integer integer(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        try {
            return Integer.valueOf(v.replace(",", ""));
        } catch (NumberFormatException e) {
            throw malformed(column, value, "expected integer");
        }
    }

    public static String borrowerStatus(String column, String code) {
        return expand(column, code, BORROWER_STATUS);
    }

    public static Boolean productActive(String column, String code) {
        return expand(column, code, PRODUCT_ACTIVE);
    }

    public static String loanStatus(String column, String code) {
        return expand(column, code, LOAN_STATUS);
    }

    public static String propertyType(String column, String code) {
        return expand(column, code, PROPERTY_TYPE);
    }

    public static String paymentType(String column, String code) {
        return expand(column, code, PAYMENT_TYPE);
    }

    public static String paymentStatus(String column, String code) {
        return expand(column, code, PAYMENT_STATUS);
    }

    public static <T> T required(String column, T value) {
        if (value == null) {
            throw new IllegalArgumentException(column + " is required but was empty");
        }
        return value;
    }

    private static <T> T expand(String column, String code, Map<String, T> mapping) {
        String v = text(code);
        if (v == null) return null;
        T expanded = mapping.get(v.toUpperCase());
        if (expanded == null) {
            throw malformed(column, code, "unknown code, expected one of " + mapping.keySet());
        }
        return expanded;
    }

    private static IllegalArgumentException malformed(String column, String value, String reason) {
        return new IllegalArgumentException(column + " has malformed value '" + value + "' (" + reason + ")");
    }
}
