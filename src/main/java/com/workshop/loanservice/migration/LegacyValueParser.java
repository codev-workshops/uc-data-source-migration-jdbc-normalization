package com.workshop.loanservice.migration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;

public final class LegacyValueParser {

    public static final DateTimeFormatter LEGACY_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private LegacyValueParser() {
    }

    // =========================================================================
    // LENIENT PARSERS (for legacy read path)
    // =========================================================================

    public static BigDecimal parseLegacyAmount(String amount) {
        if (amount == null || amount.isBlank()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return new BigDecimal(amount.replace(",", "").trim()).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal parseLegacyDecimal(String value) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(value.trim());
    }

    public static Integer parseLegacyInteger(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Integer.parseInt(value.trim());
    }

    public static LocalDate parseLegacyDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return LocalDate.parse(value.trim(), LEGACY_DATE_FORMAT);
    }

    public static String expandStatusCode(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "ACT" -> "Active";
            case "CLO" -> "Closed";
            case "DFT" -> "Default";
            case "FRB" -> "Forbearance";
            default -> code;
        };
    }

    public static String expandPropertyType(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "SFR" -> "Single Family Residence";
            case "CND" -> "Condominium";
            case "MFR" -> "Multi-Family Residence";
            case "TWN" -> "Townhouse";
            default -> code;
        };
    }

    public static String expandPaymentType(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "REG" -> "Regular";
            case "EXT" -> "Extra";
            case "PRT" -> "Partial";
            case "PRE" -> "Prepayment";
            default -> code;
        };
    }

    public static String expandPaymentStatus(String code) {
        if (code == null) return "Unknown";
        return switch (code) {
            case "PST" -> "Posted";
            case "REV" -> "Reversed";
            case "NSF" -> "Non-Sufficient Funds";
            case "PND" -> "Pending";
            default -> code;
        };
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
        try {
            return new BigDecimal(value.replace(",", "").trim()).setScale(2, RoundingMode.HALF_UP);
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
