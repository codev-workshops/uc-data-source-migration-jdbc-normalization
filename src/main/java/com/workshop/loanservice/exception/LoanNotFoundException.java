package com.workshop.loanservice.exception;

public class LoanNotFoundException extends RuntimeException {

    public LoanNotFoundException(String loanAccountNumber) {
        super("Loan not found: " + loanAccountNumber);
    }
}
