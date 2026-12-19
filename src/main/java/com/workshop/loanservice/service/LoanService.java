package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.function.Function;

/**
 * Entry point for the controllers. Routes each read to the data source selected by the
 * runtime {@link ReadMode} flag:
 * <ul>
 *   <li>MODERN: {@link ModernLoanReadSource} (default)</li>
 *   <li>LEGACY: {@link LegacyLoanReadSource}</li>
 *   <li>SHADOW: serves legacy and compares it with modern via {@link ShadowReadComparator}</li>
 * </ul>
 * Not transactional itself: each source runs in its own read-only transaction, so a failed
 * shadow read cannot mark the served read's transaction for rollback.
 */
@Service
public class LoanService {

    private final ReadModeHolder readMode;
    private final LoanReadSource legacy;
    private final LoanReadSource modern;
    private final ShadowReadComparator shadow;

    public LoanService(ReadModeHolder readMode,
                       LegacyLoanReadSource legacy,
                       ModernLoanReadSource modern,
                       ShadowReadComparator shadow) {
        this.readMode = readMode;
        this.legacy = legacy;
        this.modern = modern;
        this.shadow = shadow;
    }

    public List<LoanSummaryDto> getAllLoans() {
        return read("getAllLoans", LoanReadSource::getAllLoans);
    }

    public LoanSummaryDto getLoanById(String loanAccountNumber) {
        return read("getLoanById(" + loanAccountNumber + ")", s -> s.getLoanById(loanAccountNumber));
    }

    public List<BorrowerDto> getAllBorrowers() {
        return read("getAllBorrowers", LoanReadSource::getAllBorrowers);
    }

    public BorrowerDto getBorrowerById(String borrowerId) {
        return read("getBorrowerById(" + borrowerId + ")", s -> s.getBorrowerById(borrowerId));
    }

    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return read("getPaymentsByLoan(" + loanAccountNumber + ")", s -> s.getPaymentsByLoan(loanAccountNumber));
    }

    private <T> T read(String operation, Function<LoanReadSource, T> call) {
        return switch (readMode.get()) {
            case MODERN -> call.apply(modern);
            case LEGACY -> call.apply(legacy);
            case SHADOW -> shadow.read(operation, () -> call.apply(legacy), () -> call.apply(modern));
        };
    }
}
