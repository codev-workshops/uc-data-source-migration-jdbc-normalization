package com.workshop.loanservice.entity;

/** Stored values of {@code borrowers.status}; legacy {@code ACT}/{@code INA}. Must match the Flyway CHECK constraint (DV5). */
public enum BorrowerStatus {
    ACTIVE, INACTIVE
}
