package com.workshop.loanservice.entity;

/** Stored values of {@code payments.status}; legacy {@code PST}/{@code REV}/{@code NSF}/{@code PND}. Must match the Flyway CHECK constraint (DV5). */
public enum PaymentStatus {
    POSTED, REVERSED, NSF, PENDING
}
