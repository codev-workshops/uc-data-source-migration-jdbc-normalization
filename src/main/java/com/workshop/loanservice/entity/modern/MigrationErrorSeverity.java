package com.workshop.loanservice.entity.modern;

public enum MigrationErrorSeverity {
    /** Row was quarantined and not migrated. */
    ERROR,
    /** Row was migrated but something needs review (e.g. denormalized name mismatch). */
    WARNING
}
