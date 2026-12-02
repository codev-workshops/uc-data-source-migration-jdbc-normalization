package com.workshop.loanservice.config;

/**
 * Values of {@code app.loan-service.mode}. {@code MIGRATION} arrives in S3B; any other value fails startup.
 */
public enum LoanServiceMode {
    LEGACY,
    MODERN
}
