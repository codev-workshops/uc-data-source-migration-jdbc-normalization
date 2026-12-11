package com.workshop.loanservice.service;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.config.DataSourceMode;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.service.provider.LegacyLoanDataProvider;
import com.workshop.loanservice.service.provider.LoanDataProvider;
import com.workshop.loanservice.service.provider.ModernLoanDataProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Function;

/**
 * Serves API reads from the provider selected by {@code app.datasource.mode} (evaluated per call):
 * legacy, modern, or dual-read (serve legacy, shadow-read modern, log differences).
 */
@Service
public class LoanService {

    private static final Logger log = LoggerFactory.getLogger(LoanService.class);

    private final AppProperties properties;
    private final LoanDataProvider legacy;
    private final LoanDataProvider modern;
    private final DualReadComparator comparator;

    public LoanService(AppProperties properties, LegacyLoanDataProvider legacy, ModernLoanDataProvider modern,
                       DualReadComparator comparator) {
        this.properties = properties;
        this.legacy = legacy;
        this.modern = modern;
        this.comparator = comparator;
    }

    public List<LoanSummaryDto> getAllLoans() {
        return read("getAllLoans", LoanDataProvider::getAllLoans);
    }

    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        return read("getLoanById(" + loanAccountNumber + ")", p -> p.findLoan(loanAccountNumber))
                .orElseThrow(() -> new ResourceNotFoundException("Loan", loanAccountNumber));
    }

    public List<BorrowerDto> getAllBorrowers() {
        return read("getAllBorrowers", LoanDataProvider::getAllBorrowers);
    }

    public BorrowerDto getBorrowerById(String borrowerId) {
        return read("getBorrowerById(" + borrowerId + ")", p -> p.findBorrower(borrowerId))
                .orElseThrow(() -> new ResourceNotFoundException("Borrower", borrowerId));
    }

    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return read("getPaymentsByLoan(" + loanAccountNumber + ")", p -> p.getPaymentsByLoan(loanAccountNumber));
    }

    public DataSourceMode mode() {
        return properties.getDatasource().getMode();
    }

    private <T> T read(String operation, Function<LoanDataProvider, T> call) {
        return switch (mode()) {
            case LEGACY -> call.apply(legacy);
            case MODERN -> call.apply(modern);
            case DUAL_READ -> dualRead(operation, call);
        };
    }

    private <T> T dualRead(String operation, Function<LoanDataProvider, T> call) {
        T served = call.apply(legacy);
        try {
            comparator.compare(operation, served, call.apply(modern));
        } catch (RuntimeException e) {
            log.warn("DUAL-READ ERROR {}: modern read failed: {}", operation, e.toString());
        }
        return served;
    }
}
