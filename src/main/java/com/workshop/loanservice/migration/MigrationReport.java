package com.workshop.loanservice.migration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-table outcome of a {@link DataMigrationService#migrate()} run.
 */
public class MigrationReport {

    public static final class TableStats {
        private int read;
        private int migrated;
        private int skippedDuplicates;
        private final List<String> errors = new ArrayList<>();

        public int getRead() { return read; }
        public int getMigrated() { return migrated; }
        public int getSkippedDuplicates() { return skippedDuplicates; }
        public int getFailed() { return errors.size(); }
        public List<String> getErrors() { return Collections.unmodifiableList(errors); }

        @Override
        public String toString() {
            return "read=" + read + ", migrated=" + migrated
                    + ", skippedDuplicates=" + skippedDuplicates + ", failed=" + getFailed();
        }
    }

    private final Map<String, TableStats> tables = new LinkedHashMap<>();

    TableStats table(String name) {
        return tables.computeIfAbsent(name, k -> new TableStats());
    }

    void recordRead(String table) { table(table).read++; }
    void recordMigrated(String table) { table(table).migrated++; }
    void recordDuplicate(String table) { table(table).skippedDuplicates++; }
    void recordError(String table, String legacyKey, String message) {
        table(table).errors.add(legacyKey + ": " + message);
    }

    public Map<String, TableStats> getTables() {
        return Collections.unmodifiableMap(tables);
    }

    public TableStats get(String table) {
        return tables.getOrDefault(table, new TableStats());
    }

    public boolean hasErrors() {
        return tables.values().stream().anyMatch(t -> t.getFailed() > 0);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("MigrationReport");
        tables.forEach((name, stats) -> sb.append("\n  ").append(name).append(": ").append(stats));
        tables.forEach((name, stats) -> stats.errors.forEach(e -> sb.append("\n  [").append(name).append("] ").append(e)));
        return sb.toString();
    }
}
