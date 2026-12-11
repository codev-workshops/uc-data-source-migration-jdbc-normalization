package com.workshop.loanservice.migration;

public class MigrationInProgressException extends RuntimeException {

    public MigrationInProgressException() {
        super("A migration run is already in progress");
    }
}
