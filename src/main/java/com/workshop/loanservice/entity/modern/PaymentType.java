package com.workshop.loanservice.entity.modern;

public enum PaymentType implements DisplayNamed {
    REGULAR("Regular"),
    EXTRA("Extra"),
    PARTIAL("Partial"),
    PREPAYMENT("Prepayment");

    private final String displayName;

    PaymentType(String displayName) {
        this.displayName = displayName;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }
}
