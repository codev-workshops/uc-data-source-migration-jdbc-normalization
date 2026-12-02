package com.workshop.loanservice.entity;

/** Stored values of {@code payments.type}; legacy {@code REG}/{@code EXT}/{@code PRT}/{@code PRE}. Must match the Flyway CHECK constraint (DV5). */
public enum PaymentType {
    REGULAR, EXTRA, PARTIAL, PREPAYMENT
}
