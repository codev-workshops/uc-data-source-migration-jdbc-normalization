package com.workshop.loanservice.migration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Converts legacy all-VARCHAR CDW values into proper Java types,
 * following data/mappings/column_mappings.md.
 *
 * Blank values become {@code null}; anything non-blank that cannot be parsed
 * raises {@link MalformedLegacyValueException} so the row is rejected rather than silently altered.
 */
public final class LegacyValueParser {

    private static final DateTimeFormatter LEGACY_DATE =
            DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");
    private static final Pattern GROUPED_AMOUNT = Pattern.compile("-?\\d{1,3}(,\\d{3})*(\\.\\d+)?|-?\\d+(\\.\\d+)?");

    private LegacyValueParser() {
    }

    public static String text(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }

    public static String requiredText(String column, String value) {
        return require(column, value, text(value));
    }

    /** Parses amounts such as "285,000" or "1,487.02". */
    public static BigDecimal amount(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        if (!GROUPED_AMOUNT.matcher(v).matches()) {
            throw new MalformedLegacyValueException(column, value, "not a valid amount");
        }
        return new BigDecimal(v.replace(",", ""));
    }

    public static BigDecimal requiredAmount(String column, String value) {
        return require(column, value, amount(column, value));
    }

    /** Parses plain decimals such as "4.750" or "82.5" (no thousands separators). */
    public static BigDecimal decimal(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        if (!NUMBER.matcher(v).matches()) {
            throw new MalformedLegacyValueException(column, value, "not a valid decimal");
        }
        return new BigDecimal(v);
    }

    public static BigDecimal requiredDecimal(String column, String value) {
        return require(column, value, decimal(column, value));
    }

    /** Parses an amount and rejects it unless it fits the target {@code DECIMAL(precision, scale)} column. */
    public static BigDecimal amount(String column, String value, int precision, int scale) {
        return fit(column, value, amount(column, value), precision, scale);
    }

    public static BigDecimal requiredAmount(String column, String value, int precision, int scale) {
        return require(column, value, amount(column, value, precision, scale));
    }

    /** Parses a decimal and rejects it unless it fits the target {@code DECIMAL(precision, scale)} column. */
    public static BigDecimal decimal(String column, String value, int precision, int scale) {
        return fit(column, value, decimal(column, value), precision, scale);
    }

    public static BigDecimal requiredDecimal(String column, String value, int precision, int scale) {
        return require(column, value, decimal(column, value, precision, scale));
    }

    /**
     * The database would silently round extra decimal places and fail the whole insert on too many
     * integer digits, so both are rejected here as malformed values instead.
     */
    private static BigDecimal fit(String column, String raw, BigDecimal parsed, int precision, int scale) {
        if (parsed == null) return null;
        BigDecimal stripped = parsed.stripTrailingZeros();
        int integerDigits = stripped.precision() - stripped.scale();
        if (stripped.scale() > scale || integerDigits > precision - scale) {
            throw new MalformedLegacyValueException(column, raw,
                    "does not fit DECIMAL(" + precision + "," + scale + ")");
        }
        return parsed;
    }

    public static Integer integer(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        try {
            return Integer.valueOf(v);
        } catch (NumberFormatException e) {
            throw new MalformedLegacyValueException(column, value, "not a valid integer");
        }
    }

    public static Integer requiredInteger(String column, String value) {
        return require(column, value, integer(column, value));
    }

    /** Parses MM/DD/YYYY strictly (e.g. 02/30/2020 is rejected). */
    public static LocalDate date(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        try {
            return LocalDate.parse(v, LEGACY_DATE);
        } catch (DateTimeParseException e) {
            throw new MalformedLegacyValueException(column, value, "not a valid MM/DD/YYYY date");
        }
    }

    public static LocalDate requiredDate(String column, String value) {
        return require(column, value, date(column, value));
    }

    public static LocalDateTime timestamp(String column, String value) {
        LocalDate d = date(column, value);
        return d == null ? null : d.atStartOfDay();
    }

    /**
     * Expands a short legacy code using {@code codes}. Unknown codes are kept as-is,
     * matching the legacy service which displayed unknown codes verbatim.
     */
    public static String expandCode(String value, Map<String, String> codes) {
        String v = text(value);
        if (v == null) return null;
        return codes.getOrDefault(v, v);
    }

    public static String requiredCode(String column, String value, Map<String, String> codes) {
        return require(column, value, expandCode(value, codes));
    }

    /** ACT -> true, INA -> false. */
    public static Boolean activeFlag(String column, String value) {
        String v = text(value);
        if (v == null) return null;
        return switch (v) {
            case "ACT" -> Boolean.TRUE;
            case "INA" -> Boolean.FALSE;
            default -> throw new MalformedLegacyValueException(column, value, "expected ACT or INA");
        };
    }

    private static <T> T require(String column, String raw, T parsed) {
        if (parsed == null) {
            throw new MalformedLegacyValueException(column, raw, "required value is missing");
        }
        return parsed;
    }
}
