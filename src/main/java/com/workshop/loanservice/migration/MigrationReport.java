package com.workshop.loanservice.migration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-table outcome of a {@link LegacyDataMigrationService#migrate()} run.
 */
public class MigrationReport {

    public static final class TableResult {
        private int inserted;
        private int skippedExisting;
        private int rejected;

        public int getInserted() { return inserted; }
        public int getSkippedExisting() { return skippedExisting; }
        public int getRejected() { return rejected; }

        @Override
        public String toString() {
            return "inserted=" + inserted + ", skippedExisting=" + skippedExisting + ", rejected=" + rejected;
        }
    }

    private final Map<String, TableResult> tables = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();

    void inserted(String table) { table(table).inserted++; }

    void skippedExisting(String table) { table(table).skippedExisting++; }

    void rejected(String table, String legacyKey, String reason) {
        table(table).rejected++;
        errors.add(table + "[" + legacyKey + "]: " + reason);
    }

    public TableResult table(String table) {
        return tables.computeIfAbsent(table, t -> new TableResult());
    }

    public Map<String, TableResult> getTables() { return tables; }

    public List<String> getErrors() { return errors; }

    @Override
    public String toString() {
        return "MigrationReport" + tables + (errors.isEmpty() ? "" : " errors=" + errors);
    }
}
