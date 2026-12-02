package com.workshop.loanservice.migration.utility;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

/**
 * Strict conversion of legacy strings (rule C1). Values arrive trimmed and non-blank; anything that
 * doesn't fit exactly is rejected, never guessed or defaulted. No Spring dependencies.
 */
public class LegacyValueParser {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MM/dd/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);
    private static final Pattern NUMBER = Pattern.compile("-?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?");
    private static final Pattern INTEGER = Pattern.compile("-?\\d+");

    public LocalDate date(String value) {
        try {
            return LocalDate.parse(value, DATE);
        } catch (DateTimeParseException e) {
            throw new InvalidLegacyValueException("INVALID_DATE", "'" + value + "' is not a valid MM/dd/yyyy date");
        }
    }

    /** Removes thousands separators and returns the value at the column's scale. */
    public BigDecimal decimal(String value, int precision, int scale) {
        if (!NUMBER.matcher(value).matches()) {
            throw new InvalidLegacyValueException("INVALID_NUMBER", "'" + value + "' is not a number");
        }
        BigDecimal number = new BigDecimal(value.replace(",", ""));
        if (number.stripTrailingZeros().scale() > scale) {
            throw new InvalidLegacyValueException("TOO_MANY_DECIMALS",
                    "'" + value + "' has more than " + scale + " decimal places");
        }
        BigDecimal scaled = number.setScale(scale);
        if (scaled.abs().toBigInteger().toString().length() > precision - scale) {
            throw new InvalidLegacyValueException("OUT_OF_RANGE",
                    "'" + value + "' does not fit DECIMAL(" + precision + "," + scale + ")");
        }
        return scaled;
    }

    public Integer integer(String value) {
        if (!INTEGER.matcher(value).matches()) {
            throw new InvalidLegacyValueException("INVALID_INTEGER", "'" + value + "' is not a whole number");
        }
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException e) {
            throw new InvalidLegacyValueException("OUT_OF_RANGE", "'" + value + "' does not fit INTEGER");
        }
    }
}
