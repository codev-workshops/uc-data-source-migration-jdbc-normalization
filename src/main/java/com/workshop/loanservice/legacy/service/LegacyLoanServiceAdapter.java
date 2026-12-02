package com.workshop.loanservice.legacy.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.service.LoanOperations;

import java.util.List;

/**
 * Exposes the original, unchanged {@link LoanService} as {@link LoanOperations}. Pass-through only:
 * no logic, no exception handling.
 */
@Deprecated
public class LegacyLoanServiceAdapter implements LoanOperations {

    private final LoanService delegate;

    public LegacyLoanServiceAdapter(LoanService delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<LoanSummaryDto> getAllLoans() {
        return delegate.getAllLoans();
    }

    @Override
    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        return delegate.getLoanById(loanAccountNumber);
    }

    @Override
    public List<BorrowerDto> getAllBorrowers() {
        return delegate.getAllBorrowers();
    }

    @Override
    public BorrowerDto getBorrowerById(String borrowerId) {
        return delegate.getBorrowerById(borrowerId);
    }

    @Override
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return delegate.getPaymentsByLoan(loanAccountNumber);
    }
}
