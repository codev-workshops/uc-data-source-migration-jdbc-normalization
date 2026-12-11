package com.workshop.loanservice.entity.modern;

public enum PaymentStatus implements DisplayNamed {
    POSTED("Posted"),
    REVERSED("Reversed"),
    NSF("Non-Sufficient Funds"),
    PENDING("Pending");

    private final String displayName;

    PaymentStatus(String displayName) {
        this.displayName = displayName;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }
}
