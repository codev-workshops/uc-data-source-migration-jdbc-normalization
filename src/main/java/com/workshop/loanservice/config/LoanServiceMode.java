package com.workshop.loanservice.config;

/**
 * Values of {@code app.loan-service.mode}. {@code MODERN} arrives in S3 and {@code MIGRATION} in S3B;
 * any other value fails startup.
 */
public enum LoanServiceMode {
    LEGACY
}
