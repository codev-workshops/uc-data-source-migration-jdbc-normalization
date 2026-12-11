package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.BorrowerStatus;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.entity.modern.PropertyType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Conversion rules from data/mappings/column_mappings.md. Every method returns {@code null} for a
 * null/blank input and throws {@link MalformedValueException} instead of guessing or rounding.
 */
public final class LegacyValueParser {

    public static final DateTimeFormatter LEGACY_DATE =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);

    private static final Pattern AMOUNT = Pattern.compile("-?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?");
    private static final Pattern DECIMAL = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern INTEGER = Pattern.compile("-?\\d+");

    private static final Map<String, BorrowerStatus> BORROWER_STATUS =
            Map.of("ACT", BorrowerStatus.ACTIVE, "INA", BorrowerStatus.INACTIVE);
    private static final Map<String, LoanStatus> LOAN_STATUS = Map.of(
            "ACT", LoanStatus.ACTIVE, "CLO", LoanStatus.CLOSED,
            "DFT", LoanStatus.DEFAULT, "FRB", LoanStatus.FORBEARANCE);
    private static final Map<String, PropertyType> PROPERTY_TYPE = Map.of(
            "SFR", PropertyType.SINGLE_FAMILY, "CND", PropertyType.CONDOMINIUM,
            "MFR", PropertyType.MULTI_FAMILY, "TWN", PropertyType.TOWNHOUSE);
    private static final Map<String, PaymentType> PAYMENT_TYPE = Map.of(
            "REG", PaymentType.REGULAR, "EXT", PaymentType.EXTRA,
            "PRT", PaymentType.PARTIAL, "PRE", PaymentType.PREPAYMENT);
    private static final Map<String, PaymentStatus> PAYMENT_STATUS = Map.of(
            "PST", PaymentStatus.POSTED, "REV", PaymentStatus.REVERSED,
            "NSF", PaymentStatus.NSF, "PND", PaymentStatus.PENDING);
    private static final Map<String, Boolean> PRODUCT_ACTIVE = Map.of("ACT", Boolean.TRUE, "INA", Boolean.FALSE);

    private static final Set<String> PRODUCT_TYPES = Set.of("FXD", "ARM", "FHA", "VA");
    private static final Set<String> RATE_TYPES = Set.of("FIXED", "VARIABLE");

    private static final Map<Enum<?>, String> LEGACY_CODES = new HashMap<>();

    static {
        for (Map<String, ? extends Enum<?>> mapping
                : java.util.List.of(BORROWER_STATUS, LOAN_STATUS, PROPERTY_TYPE, PAYMENT_TYPE, PAYMENT_STATUS)) {
            mapping.forEach((code, value) -> LEGACY_CODES.put(value, code));
        }
    }

    private LegacyValueParser() {
    }

    public static boolean isBlank(String raw) {
        return raw == null || raw.isBlank();
    }

    /** MM/DD/YYYY → LocalDate (strict: rejects 02/30/2020, 2020-01-01, 1/5/2020). */
    public static LocalDate parseDate(String raw) {
        if (isBlank(raw)) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim(), LEGACY_DATE);
        } catch (DateTimeParseException e) {
            throw new MalformedValueException("expected a valid MM/DD/YYYY date");
        }
    }

    /** "1,487.02" → 1487.02, validated against the target DECIMAL(precision, scale). */
    public static BigDecimal parseAmount(String raw, int precision, int scale) {
        if (isBlank(raw)) {
            return null;
        }
        String value = raw.trim();
        if (!AMOUNT.matcher(value).matches()) {
            throw new MalformedValueException("expected an amount like 1,234.56");
        }
        return checkFits(new BigDecimal(value.replace(",", "")), precision, scale);
    }

    /** Plain decimal without thousands separators (interest rate, LTV). */
    public static BigDecimal parseDecimal(String raw, int precision, int scale) {
        if (isBlank(raw)) {
            return null;
        }
        String value = raw.trim();
        if (!DECIMAL.matcher(value).matches()) {
            throw new MalformedValueException("expected a decimal number");
        }
        return checkFits(new BigDecimal(value), precision, scale);
    }

    public static Integer parseInteger(String raw) {
        if (isBlank(raw)) {
            return null;
        }
        String value = raw.trim();
        if (!INTEGER.matcher(value).matches()) {
            throw new MalformedValueException("expected an integer");
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new MalformedValueException("integer out of range");
        }
    }

    public static BorrowerStatus borrowerStatus(String raw) {
        return code(raw, BORROWER_STATUS);
    }

    public static LoanStatus loanStatus(String raw) {
        return code(raw, LOAN_STATUS);
    }

    public static PropertyType propertyType(String raw) {
        return code(raw, PROPERTY_TYPE);
    }

    public static PaymentType paymentType(String raw) {
        return code(raw, PAYMENT_TYPE);
    }

    public static PaymentStatus paymentStatus(String raw) {
        return code(raw, PAYMENT_STATUS);
    }

    public static Boolean productActive(String raw) {
        return code(raw, PRODUCT_ACTIVE);
    }

    public static String productType(String raw) {
        return allowed(raw, PRODUCT_TYPES);
    }

    public static String rateType(String raw) {
        return allowed(raw, RATE_TYPES);
    }

    /** Inverse of the code expansions (ACTIVE → "ACT"); used by reconciliation spot-checks. */
    public static String legacyCodeOf(Enum<?> value) {
        return value == null ? null : LEGACY_CODES.get(value);
    }

    public static String legacyProductStatusOf(Boolean active) {
        if (active == null) {
            return null;
        }
        return active ? "ACT" : "INA";
    }

    private static <T> T code(String raw, Map<String, T> mapping) {
        if (isBlank(raw)) {
            return null;
        }
        T value = mapping.get(raw.trim());
        if (value == null) {
            throw new MalformedValueException("unknown code; expected one of " + new TreeSet<>(mapping.keySet()));
        }
        return value;
    }

    private static String allowed(String raw, Set<String> values) {
        if (isBlank(raw)) {
            return null;
        }
        String value = raw.trim();
        if (!values.contains(value)) {
            throw new MalformedValueException("unknown code; expected one of " + new TreeSet<>(values));
        }
        return value;
    }

    private static BigDecimal checkFits(BigDecimal value, int precision, int scale) {
        if (value.scale() > scale) {
            try {
                value = value.setScale(scale, RoundingMode.UNNECESSARY);
            } catch (ArithmeticException e) {
                throw new MalformedValueException(
                        "more than " + scale + " decimal places; DECIMAL(" + precision + "," + scale + ") would round it");
            }
        }
        if (value.precision() - value.scale() > precision - scale) {
            throw new MalformedValueException("value too large for DECIMAL(" + precision + "," + scale + ")");
        }
        return value;
    }
}
