package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.config.ModernDataSourceConfig;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Reads the normalized modern tables through typed entities (no string parsing). */
@Component
@Transactional(transactionManager = ModernDataSourceConfig.TRANSACTION_MANAGER, readOnly = true)
public class ModernLoanDataProvider implements LoanDataProvider {

    private final BorrowerRepository borrowers;
    private final LoanAccountRepository accounts;
    private final PaymentRepository payments;
    private final ModernDtoMapper mapper;

    public ModernLoanDataProvider(BorrowerRepository borrowers, LoanAccountRepository accounts,
                                  PaymentRepository payments, ModernDtoMapper mapper) {
        this.borrowers = borrowers;
        this.accounts = accounts;
        this.payments = payments;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "modern";
    }

    @Override
    public List<LoanSummaryDto> getAllLoans() {
        return accounts.findAllWithBorrowerAndProduct().stream().map(mapper::toLoanSummary).toList();
    }

    @Override
    public Optional<LoanSummaryDto> findLoan(String loanAccountNumber) {
        return accounts.findByAccountNumberWithBorrowerAndProduct(loanAccountNumber).map(mapper::toLoanSummary);
    }

    @Override
    public List<BorrowerDto> getAllBorrowers() {
        return borrowers.findAllByOrderByIdAsc().stream().map(mapper::toBorrowerDto).toList();
    }

    @Override
    public Optional<BorrowerDto> findBorrower(String borrowerId) {
        return borrowers.findByExternalId(borrowerId).map(borrower -> {
            BorrowerDto dto = mapper.toBorrowerDto(borrower);
            dto.setLoans(accounts.findByBorrowerExternalIdWithProduct(borrowerId).stream()
                    .map(mapper::toLoanSummary).toList());
            return dto;
        });
    }

    @Override
    public List<PaymentDto> getPaymentsByLoan(String loanAccountNumber) {
        return payments.findByLoanAccountNumberOrderByPaymentDateDesc(loanAccountNumber).stream()
                .map(mapper::toPaymentDto).toList();
    }
}
