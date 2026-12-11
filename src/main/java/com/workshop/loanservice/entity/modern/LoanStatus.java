package com.workshop.loanservice.entity.modern;

public enum LoanStatus implements DisplayNamed {
    ACTIVE("Active"),
    CLOSED("Closed"),
    DEFAULT("Default"),
    FORBEARANCE("Forbearance");

    private final String displayName;

    LoanStatus(String displayName) {
        this.displayName = displayName;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }
}
