package com.workshop.loanservice.migration;

/** Per-source-table outcome of a migration run. Every legacy row is migrated, already present, or quarantined. */
public record EntityCounts(String sourceTable, String targetTable, int legacyRows, int migrated,
                           int alreadyPresent, int quarantined, int warnings) {
}
