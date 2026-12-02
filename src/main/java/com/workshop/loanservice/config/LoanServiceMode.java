package com.workshop.loanservice.config;

/**
 * Values of {@code app.loan-service.mode}; any other value fails startup. {@code MIGRATION} is served by the
 * removable {@code migration.parallelrun} package.
 */
public enum LoanServiceMode {
    LEGACY,
    MIGRATION,
    MODERN
}
