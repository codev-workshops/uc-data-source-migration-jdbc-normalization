package com.workshop.loanservice.migration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Outcome of a legacy-to-modern migration run: per-table counts, per-record
 * failures, and reconciliation discrepancies between the two data sources.
 */
public class MigrationReport {

    public static class TableResult {
        private final String table;
        private int legacyRows;
        private int migrated;
        private int skippedDuplicates;
        private final List<String> failures = new ArrayList<>();

        TableResult(String table) { this.table = table; }

        void recordLegacyRow() { legacyRows++; }
        void recordMigrated() { migrated++; }
        void recordDuplicate() { skippedDuplicates++; }
        void recordFailure(String legacyId, String reason) { failures.add(legacyId + ": " + reason); }

        public String getTable() { return table; }
        public int getLegacyRows() { return legacyRows; }
        public int getMigrated() { return migrated; }
        public int getSkippedDuplicates() { return skippedDuplicates; }
        public List<String> getFailures() { return failures; }

        @Override
        public String toString() {
            return String.format("%s: legacy=%d migrated=%d skipped(duplicate)=%d failed=%d",
                    table, legacyRows, migrated, skippedDuplicates, failures.size());
        }
    }

    private final Map<String, TableResult> tables = new LinkedHashMap<>();
    private final List<String> discrepancies = new ArrayList<>();

    TableResult table(String name) {
        return tables.computeIfAbsent(name, TableResult::new);
    }

    void addDiscrepancy(String discrepancy) {
        discrepancies.add(discrepancy);
    }

    public TableResult getTable(String name) { return tables.get(name); }
    public Map<String, TableResult> getTables() { return tables; }
    public List<String> getDiscrepancies() { return discrepancies; }

    public boolean isValid() {
        return discrepancies.isEmpty() && tables.values().stream().allMatch(t -> t.getFailures().isEmpty());
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Migration report (valid=").append(isValid()).append(")");
        tables.values().forEach(t -> {
            sb.append("\n  ").append(t);
            t.getFailures().forEach(f -> sb.append("\n    FAILED ").append(f));
        });
        discrepancies.forEach(d -> sb.append("\n  MISMATCH ").append(d));
        return sb.toString();
    }
}
