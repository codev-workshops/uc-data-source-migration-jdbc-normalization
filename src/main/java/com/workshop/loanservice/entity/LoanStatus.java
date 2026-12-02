package com.workshop.loanservice.entity;

/** Stored values of {@code loan_accounts.status}; legacy {@code ACT}/{@code CLO}/{@code DFT}/{@code FRB}. Must match the Flyway CHECK constraint (DV5). */
public enum LoanStatus {
    ACTIVE, CLOSED, DEFAULT, FORBEARANCE
}
