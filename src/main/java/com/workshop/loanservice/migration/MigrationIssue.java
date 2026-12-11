package com.workshop.loanservice.migration;

import com.workshop.loanservice.entity.modern.MigrationErrorSeverity;

/** A quarantined row (ERROR) or a migrated row needing review (WARNING). Raw values stay in migration_errors. */
public record MigrationIssue(MigrationErrorSeverity severity, String sourceTable, String sourceKey,
                             String field, String message) {
}
