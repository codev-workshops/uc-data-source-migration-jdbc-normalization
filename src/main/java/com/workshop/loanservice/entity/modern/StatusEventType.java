package com.workshop.loanservice.entity.modern;

public enum StatusEventType {
    /** Initial audit row written when a record is migrated from the legacy CDW tables. */
    MIGRATED,
    /** A status transition after migration. */
    STATUS_CHANGE
}
