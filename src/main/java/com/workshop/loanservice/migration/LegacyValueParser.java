package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.BorrowerStatus;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;

/**
 * Converts legacy CDW string values into typed modern values, following
 * {@code data/mappings/column_mappings.md}. Blank input becomes {@code null};
 * malformed input throws {@link LegacyDataException}.
 */
public final class LegacyValueParser {

    private static final DateTimeFormatter LEGACY_DATE =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static final Map<String, LoanStatus> LOAN_STATUS = Map.of(
            "ACT", LoanStatus.ACTIVE,
            "CLO", LoanStatus.CLOSED,
            "DFT", LoanStatus.DEFAULT,
            "FRB", LoanStatus.FORBEARANCE);

    private static final Map<String, BorrowerStatus> BORROWER_STATUS = Map.of(
            "ACT", BorrowerStatus.ACTIVE,
            "INA", BorrowerStatus.INACTIVE);

    private static final Map<String, Boolean> PRODUCT_ACTIVE = Map.of(
            "ACT", Boolean.TRUE,
            "INA", Boolean.FALSE);

    private static final Map<String, PaymentType> PAYMENT_TYPE = Map.of(
            "REG", PaymentType.REGULAR,
            "EXT", PaymentType.EXTRA,
            "PRT", PaymentType.PARTIAL,
            "PRE", PaymentType.PREPAYMENT);

    private static final Map<String, PaymentStatus> PAYMENT_STATUS = Map.of(
            "PST", PaymentStatus.POSTED,
            "REV", PaymentStatus.REVERSED,
            "NSF", PaymentStatus.NSF,
            "PND", PaymentStatus.PENDING);

    private static final Map<String, String> PROPERTY_TYPE = Map.of(
            "SFR", "Single Family Residence",
            "CND", "Condominium",
            "MFR", "Multi-Family Residence",
            "TWN", "Townhouse");

    private LegacyValueParser() {
    }

    public static LocalDate date(String field, String value) {
        if (isBlank(value)) return null;
        try {
            return LocalDate.parse(value.trim(), LEGACY_DATE);
        } catch (DateTimeParseException e) {
            throw new LegacyDataException(field, value, "expected MM/DD/YYYY");
        }
    }

    public static LocalDateTime timestamp(String field, String value) {
        LocalDate date = date(field, value);
        return date == null ? null : date.atStartOfDay();
    }

    public static BigDecimal amount(String field, String value) {
        if (isBlank(value)) return null;
        return decimal(field, value.replace(",", ""));
    }

    public static BigDecimal decimal(String field, String value) {
        if (isBlank(value)) return null;
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            throw new LegacyDataException(field, value, "not a number");
        }
    }

    /** Parses an amount and rejects values that don't fit a {@code DECIMAL(precision, scale)} column. */
    public static BigDecimal amount(String field, String value, int precision, int scale) {
        return fit(field, amount(field, value), precision, scale);
    }

    /** Parses a decimal and rejects values that don't fit a {@code DECIMAL(precision, scale)} column. */
    public static BigDecimal decimal(String field, String value, int precision, int scale) {
        return fit(field, decimal(field, value), precision, scale);
    }

    private static BigDecimal fit(String field, BigDecimal value, int precision, int scale) {
        if (value == null) return null;
        BigDecimal normalized = value.stripTrailingZeros();
        if (normalized.scale() > scale
                || normalized.precision() - normalized.scale() > precision - scale) {
            throw new LegacyDataException(field, value.toPlainString(),
                    "does not fit DECIMAL(" + precision + "," + scale + ")");
        }
        return value;
    }

    public static Integer integer(String field, String value) {
        if (isBlank(value)) return null;
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            throw new LegacyDataException(field, value, "not an integer");
        }
    }

    public static String text(String value) {
        return isBlank(value) ? null : value.trim();
    }

    public static <T> T required(String field, T value) {
        if (value == null) {
            throw new LegacyDataException(field, null, "required value is missing");
        }
        return value;
    }

    public static LoanStatus loanStatus(String field, String code) {
        return code(field, code, LOAN_STATUS);
    }

    public static BorrowerStatus borrowerStatus(String field, String code) {
        return code(field, code, BORROWER_STATUS);
    }

    public static Boolean productActive(String field, String code) {
        return code(field, code, PRODUCT_ACTIVE);
    }

    public static PaymentType paymentType(String field, String code) {
        return code(field, code, PAYMENT_TYPE);
    }

    public static PaymentStatus paymentStatus(String field, String code) {
        return code(field, code, PAYMENT_STATUS);
    }

    /** Unknown property codes are kept as-is, matching the legacy API behaviour. */
    public static String propertyType(String code) {
        if (isBlank(code)) return null;
        return PROPERTY_TYPE.getOrDefault(code.trim(), code.trim());
    }

    private static <T> T code(String field, String code, Map<String, T> mapping) {
        if (isBlank(code)) return null;
        T value = mapping.get(code.trim());
        if (value == null) {
            throw new LegacyDataException(field, code, "unknown code, expected one of " + mapping.keySet());
        }
        return value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
