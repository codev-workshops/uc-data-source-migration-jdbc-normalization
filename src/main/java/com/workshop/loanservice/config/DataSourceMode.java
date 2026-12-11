package com.workshop.loanservice.config;

/** Value of {@code app.datasource.mode}: which datasource serves API reads. */
public enum DataSourceMode {
    /** Read from the legacy CDW_* tables (pre-cutover default / rollback target). */
    LEGACY,
    /** Read from the normalized modern tables (post-cutover). */
    MODERN,
    /** Read from both, serve the legacy result and log any differences. */
    DUAL_READ
}
