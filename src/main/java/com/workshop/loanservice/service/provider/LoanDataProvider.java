package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;

import java.util.List;
import java.util.Optional;

/** Read-only source of API DTOs; one implementation per datasource. */
public interface LoanDataProvider {

    String name();

    List<LoanSummaryDto> getAllLoans();

    Optional<LoanSummaryDto> findLoan(String loanAccountNumber);

    /** Borrowers without their loans ({@code loans == null}), as returned by GET /api/borrowers. */
    List<BorrowerDto> getAllBorrowers();

    /** Borrower including their loans. */
    Optional<BorrowerDto> findBorrower(String borrowerId);

    /** Payments for a loan, newest first; empty when the loan is unknown. */
    List<PaymentDto> getPaymentsByLoan(String loanAccountNumber);
}
