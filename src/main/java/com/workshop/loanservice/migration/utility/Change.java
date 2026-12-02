package com.workshop.loanservice.migration.utility;

/** One line of {@code migration-changes.csv}. Values are already masked where needed. */
public record Change(String runId, String table, String legacyKey, String column, String legacyValue,
                     String storedValue, String change, String reason) {

    public static final String HEADER = "run_id,table,legacy_key,column,legacy_value,stored_value,change,reason";

    public String csv() {
        return String.join(",", escape(runId), escape(table), escape(legacyKey), escape(column),
                escape(legacyValue), escape(storedValue), escape(change), escape(reason));
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || !value.equals(value.strip())) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
