package com.workshop.loanservice.migration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Converts the columns of one legacy row, collecting every malformed/missing value instead of failing fast. */
final class RowReader {

    private final List<FieldIssue> errors = new ArrayList<>();

    <T> T read(String field, String raw, boolean required, Function<String, T> parser) {
        if (LegacyValueParser.isBlank(raw)) {
            if (required) {
                errors.add(new FieldIssue(field, raw, "required value is null/blank"));
            }
            return null;
        }
        try {
            return parser.apply(raw);
        } catch (MalformedValueException e) {
            errors.add(new FieldIssue(field, raw, e.getMessage()));
            return null;
        }
    }

    String text(String field, String raw, boolean required) {
        return read(field, raw, required, Function.identity());
    }

    /** Business identifiers are trimmed so lookups and uniqueness checks are whitespace-insensitive. */
    String key(String field, String raw) {
        return read(field, raw, true, String::trim);
    }

    void error(String field, String raw, String message) {
        errors.add(new FieldIssue(field, raw, message));
    }

    List<FieldIssue> errors() {
        return List.copyOf(errors);
    }
}
