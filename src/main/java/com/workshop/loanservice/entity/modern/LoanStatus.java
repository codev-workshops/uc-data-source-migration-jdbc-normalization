package com.workshop.loanservice.entity.modern;

public enum LoanStatus {
    ACTIVE("Active"),
    CLOSED("Closed"),
    DEFAULT("Default"),
    FORBEARANCE("Forbearance");

    private final String displayName;

    LoanStatus(String displayName) { this.displayName = displayName; }

    public String getDisplayName() { return displayName; }
}
