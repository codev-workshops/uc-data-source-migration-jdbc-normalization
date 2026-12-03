package com.workshop.loanservice.migration.utility;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Reads one legacy row with the strict rules: keeps keys and API text as stored (C15, C16), trims other text ({@code TRIMMED}), turns blanks into {@code NULL}
 * ({@code BLANK_TO_NULL}), parses values and collects every reason the row must be rejected. Changes and
 * conversion counts are kept back until the row is actually inserted.
 */
public class RowContext {

    record Error(String column, String value, String reason, String message) {
    }

    record PendingChange(String column, String legacyValue, String storedValue, String change) {
    }

    private final String table;
    private final Map<String, Object> row;
    private final LegacyValueParser parser;
    private final LegacyCodeMapper codes;
    private final List<Error> errors = new ArrayList<>();
    private final List<PendingChange> changes = new ArrayList<>();
    private final List<String[]> conversions = new ArrayList<>();
    private String key;

    public RowContext(String table, Map<String, Object> row, LegacyValueParser parser, LegacyCodeMapper codes) {
        this.table = table;
        this.row = row;
        this.parser = parser;
        this.codes = codes;
    }

    public String table() { return table; }
    public String key() { return key; }
    public LegacyCodeMapper codes() { return codes; }
    public boolean hasErrors() { return !errors.isEmpty(); }
    List<Error> errors() { return errors; }

    public List<String> reasons() {
        return errors.stream().map(e -> e.column() + ":" + e.reason()).toList();
    }

    public String raw(String column) {
        Object value = row.get(column);
        return value == null ? null : value.toString();
    }

    /** C16: the natural key, required and kept exactly as stored, so a lookup by it matches legacy. */
    public String key(String column, int maxLength) {
        key = storedKey(column, maxLength);
        return key;
    }

    /** C16: a reference to another table's natural key, required and kept exactly as stored (legacy joins match exactly). */
    public String reference(String column, int maxLength) {
        return storedKey(column, maxLength);
    }

    private String storedKey(String column, int maxLength) {
        String raw = raw(column);
        if (raw == null || raw.isBlank()) {
            return missing(column, raw, true);
        }
        if (raw.length() > maxLength) {
            errors.add(new Error(column, raw, "TOO_LONG", "longer than " + maxLength + " characters"));
            return null;
        }
        if (!raw.equals(raw.strip())) {
            changes.add(new PendingChange(column, raw, raw, "KEPT_AS_STORED"));
        }
        return raw;
    }

    public String text(String column, int maxLength, boolean required) {
        String raw = raw(column);
        if (raw == null) {
            return missing(column, null, required);
        }
        String value = raw.strip();
        if (value.isEmpty()) {
            if (!required) {
                changes.add(new PendingChange(column, raw, null, "BLANK_TO_NULL"));
            }
            return missing(column, raw, required);
        }
        if (!value.equals(raw)) {
            changes.add(new PendingChange(column, raw, value, "TRIMMED"));
        }
        if (value.length() > maxLength) {
            errors.add(new Error(column, raw, "TOO_LONG", "longer than " + maxLength + " characters"));
            return null;
        }
        return value;
    }

    /**
     * C15: text the API returns is stored exactly as legacy holds it (no trim, no blank to {@code NULL}), so the
     * API keeps returning the same value. A blank or padded value is logged as {@code KEPT_AS_STORED}.
     */
    public String verbatim(String column, int maxLength, boolean required) {
        String raw = raw(column);
        if (raw == null || (required && raw.isBlank())) {
            return missing(column, raw, required);
        }
        if (raw.length() > maxLength) {
            errors.add(new Error(column, raw, "TOO_LONG", "longer than " + maxLength + " characters"));
            return null;
        }
        if (raw.isBlank() || !raw.equals(raw.strip())) {
            changes.add(new PendingChange(column, raw, raw, "KEPT_AS_STORED"));
        }
        converted(column, "COPY");
        return raw;
    }

    /** C15 for an optional code the API returns: a blank value is kept as stored, any other value is mapped. */
    public String apiCode(String column, int maxLength, Function<String, String> mapping) {
        String raw = raw(column);
        if (raw != null && raw.isBlank()) {
            return verbatim(column, maxLength, false);
        }
        return code(column, false, mapping);
    }

    /** Direct copy without trimming, for values that must stay byte-identical (C7: {@code BORR_SSN_ENCR}). */
    public String exact(String column, int maxLength) {
        String raw = raw(column);
        if (raw != null && raw.length() > maxLength) {
            errors.add(new Error(column, raw, "TOO_LONG", "longer than " + maxLength + " characters"));
            return null;
        }
        converted(column, "COPY");
        return raw;
    }

    public String copy(String column, int maxLength, boolean required) {
        String value = text(column, maxLength, required);
        if (value != null) {
            converted(column, "COPY");
        }
        return value;
    }

    public LocalDate date(String column, boolean required) {
        return parse(column, required, "DATE", parser::date);
    }

    public LocalDateTime timestamp(String column, boolean required) {
        LocalDate date = parse(column, required, "TIMESTAMP", parser::date);
        return date == null ? null : date.atStartOfDay();
    }

    public BigDecimal decimal(String column, int precision, int scale, boolean required) {
        return parse(column, required, "DECIMAL", value -> parser.decimal(value, precision, scale));
    }

    public Integer integer(String column, boolean required) {
        return parse(column, required, "INTEGER", parser::integer);
    }

    public <T> T code(String column, boolean required, Function<String, T> mapping) {
        return parse(column, required, "CODE", mapping);
    }

    public void dropped(String column) {
        converted(column, "DROPPED");
    }

    public void lookup(String column) {
        converted(column, "LOOKUP");
    }

    public void error(String column, String value, String reason, String message) {
        errors.add(new Error(column, value, reason, message));
    }

    void flushTo(MigrationRun run, MigrationChangeLog changeLog) {
        for (PendingChange change : changes) {
            changeLog.record(run, table, key, change.column(), change.legacyValue(), change.storedValue(), change.change(), null);
        }
        for (String[] conversion : conversions) {
            run.conversion(table + "." + conversion[0], conversion[1]);
        }
    }

    void rejectTo(MigrationRun run, MigrationChangeLog changeLog, String change) {
        for (Error error : errors) {
            changeLog.record(run, table, key, error.column(), error.value(), null, change, error.reason() + ": " + error.message());
        }
    }

    private <T> T parse(String column, boolean required, String kind, Function<String, T> conversion) {
        String value = text(column, Integer.MAX_VALUE, required);
        if (value == null) {
            return null;
        }
        try {
            T result = conversion.apply(value);
            converted(column, kind);
            return result;
        } catch (InvalidLegacyValueException e) {
            errors.add(new Error(column, raw(column), e.reason(), e.getMessage()));
            return null;
        }
    }

    private String missing(String column, String raw, boolean required) {
        if (required) {
            errors.add(new Error(column, raw, "MISSING_REQUIRED", "required by the modern schema"));
        }
        return null;
    }

    private void converted(String column, String kind) {
        conversions.add(new String[] {column, kind});
    }
}
