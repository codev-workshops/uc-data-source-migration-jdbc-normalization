package com.workshop.loanservice.migration;

/**
 * Another instance holds the migration lock, so this instance did not migrate anything.
 */
public class MigrationLockedException extends RuntimeException {

    public MigrationLockedException(String message, Throwable cause) {
        super(message, cause);
    }
}
