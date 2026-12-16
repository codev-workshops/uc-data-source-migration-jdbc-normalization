package com.workshop.loanservice.migration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

public final class LegacyValueParser {

    public static final DateTimeFormatter LEGACY_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static final Pattern STRICT_AMOUNT_PATTERN =
            Pattern.compile("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+|\\d{1,3}(?:,\\d{3})+(?:\\.\\d*)?)$");

    private LegacyValueParser() {
    }

    // =========================================================================
    // STRICT PARSERS (for ETL — never fabricate zeros)
    // =========================================================================

    public static BigDecimal parseAmountStrict(String value, String column, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new LegacyParseException(column, value, "Required amount is blank");
            }
            return null;
        }
        String trimmed = value.trim();
        if (!STRICT_AMOUNT_PATTERN.matcher(trimmed).matches()) {
            throw new LegacyParseException(column, value, "Malformed amount: " + value);
        }
        try {
            return new BigDecimal(trimmed.replace(",", "")).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new LegacyParseException(column, value, "Malformed amount: " + value, ex);
        }
    }

    public static BigDecimal parseDecimalStrict(String value, String column, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new LegacyParseException(column, value, "Required decimal is blank");
            }
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException ex) {
            throw new LegacyParseException(column, value, "Malformed decimal: " + value, ex);
        }
    }

    public static Integer parseIntegerStrict(String value, String column, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new LegacyParseException(column, value, "Required integer is blank");
            }
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            throw new LegacyParseException(column, value, "Malformed integer: " + value, ex);
        }
    }

    public static LocalDate parseDateStrict(String value, String column, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new LegacyParseException(column, value, "Required date is blank");
            }
            return null;
        }
        try {
            return LocalDate.parse(value.trim(), LEGACY_DATE_FORMAT);
        } catch (DateTimeParseException ex) {
            throw new LegacyParseException(column, value, "Malformed date (expected MM/DD/YYYY): " + value, ex);
        }
    }

    public static LocalDateTime parseTimestampStrict(String value, String column, boolean required) {
        LocalDate date = parseDateStrict(value, column, required);
        return date != null ? date.atStartOfDay() : null;
    }

    public static String expandBorrowerStatusStrict(String code, String column) {
        if (code == null || code.isBlank()) {
            return "ACTIVE";
        }
        return switch (code.trim().toUpperCase()) {
            case "ACT", "ACTIVE" -> "ACTIVE";
            case "INA", "INACTIVE" -> "INACTIVE";
            default -> throw new LegacyParseException(column, code, "Unknown borrower status code: " + code);
        };
    }

    public static Boolean parseProductActiveStrict(String code, String column) {
        if (code == null || code.isBlank()) {
            throw new LegacyParseException(column, code, "Required product status code is blank");
        }
        return switch (code.trim().toUpperCase()) {
            case "ACT" -> Boolean.TRUE;
            case "INA" -> Boolean.FALSE;
            default -> throw new LegacyParseException(column, code, "Unknown product status code: " + code);
        };
    }

    public static String expandLoanStatusStrict(String code, String column) {
        if (code == null || code.isBlank()) {
            throw new LegacyParseException(column, code, "Required loan status code is blank");
        }
        return switch (code.trim().toUpperCase()) {
            case "ACT", "ACTIVE" -> "ACTIVE";
            case "CLO", "CLOSED" -> "CLOSED";
            case "DFT", "DEFAULT" -> "DEFAULT";
            case "FRB", "FORBEARANCE" -> "FORBEARANCE";
            default -> throw new LegacyParseException(column, code, "Unknown loan status code: " + code);
        };
    }

    public static String expandPaymentTypeStrict(String code, String column) {
        if (code == null || code.isBlank()) {
            throw new LegacyParseException(column, code, "Required payment type code is blank");
        }
        return switch (code.trim().toUpperCase()) {
            case "REG", "REGULAR" -> "REGULAR";
            case "EXT", "EXTRA" -> "EXTRA";
            case "PRT", "PARTIAL" -> "PARTIAL";
            case "PRE", "PREPAYMENT" -> "PREPAYMENT";
            default -> throw new LegacyParseException(column, code, "Unknown payment type code: " + code);
        };
    }

    public static String expandPaymentStatusStrict(String code, String column) {
        if (code == null || code.isBlank()) {
            throw new LegacyParseException(column, code, "Required payment status code is blank");
        }
        return switch (code.trim().toUpperCase()) {
            case "PST", "POSTED" -> "POSTED";
            case "REV", "REVERSED" -> "REVERSED";
            case "NSF" -> "NSF";
            case "PND", "PENDING" -> "PENDING";
            default -> throw new LegacyParseException(column, code, "Unknown payment status code: " + code);
        };
    }

    public static String expandPropertyTypeStrict(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return switch (code.trim().toUpperCase()) {
            case "SFR" -> "Single Family Residence";
            case "CND" -> "Condominium";
            case "MFR" -> "Multi-Family Residence";
            case "TWN" -> "Townhouse";
            default -> code.trim();
        };
    }

    // =========================================================================
    // MODERN-TO-DTO FORMATTERS
    // =========================================================================

    public static String formatLegacyDate(LocalDate date) {
        return date != null ? date.format(LEGACY_DATE_FORMAT) : null;
    }

    public static String normalizeLoanStatusForDto(String status) {
        if (status == null) return "Unknown";
        return switch (status) {
            case "ACTIVE" -> "Active";
            case "CLOSED" -> "Closed";
            case "DEFAULT" -> "Default";
            case "FORBEARANCE" -> "Forbearance";
            default -> status;
        };
    }

    public static String normalizePaymentTypeForDto(String type) {
        if (type == null) return "Unknown";
        return switch (type) {
            case "REGULAR" -> "Regular";
            case "EXTRA" -> "Extra";
            case "PARTIAL" -> "Partial";
            case "PREPAYMENT" -> "Prepayment";
            default -> type;
        };
    }

    public static String normalizePaymentStatusForDto(String status) {
        if (status == null) return "Unknown";
        return switch (status) {
            case "POSTED" -> "Posted";
            case "REVERSED" -> "Reversed";
            case "NSF" -> "Non-Sufficient Funds";
            case "PENDING" -> "Pending";
            default -> status;
        };
    }
}
