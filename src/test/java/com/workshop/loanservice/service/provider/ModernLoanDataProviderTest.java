package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.repository.modern.BorrowerRepository;
import com.workshop.loanservice.repository.modern.LoanAccountRepository;
import com.workshop.loanservice.repository.modern.PaymentRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ModernLoanDataProviderTest {

    private final BorrowerRepository borrowers = mock(BorrowerRepository.class);
    private final LoanAccountRepository accounts = mock(LoanAccountRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final ModernLoanDataProvider provider =
            new ModernLoanDataProvider(borrowers, accounts, payments, new ModernDtoMapper());

    @Test
    void readsLoans() {
        when(accounts.findAllWithBorrowerAndProduct()).thenReturn(List.of(ModernFixtures.account()));
        when(accounts.findByAccountNumberWithBorrowerAndProduct("LN-2019-00142"))
                .thenReturn(Optional.of(ModernFixtures.account()));
        when(accounts.findByAccountNumberWithBorrowerAndProduct("nope")).thenReturn(Optional.empty());

        assertThat(provider.name()).isEqualTo("modern");
        assertThat(provider.getAllLoans()).singleElement()
                .satisfies(dto -> assertThat(dto.getStatus()).isEqualTo("Active"));
        assertThat(provider.findLoan("LN-2019-00142")).isPresent();
        assertThat(provider.findLoan("nope")).isEmpty();
    }

    @Test
    void readsBorrowersWithLoansOnlyOnDetail() {
        when(borrowers.findAllByOrderByIdAsc()).thenReturn(List.of(ModernFixtures.borrower()));
        when(borrowers.findByExternalId("B-10001")).thenReturn(Optional.of(ModernFixtures.borrower()));
        when(accounts.findByBorrowerExternalIdWithProduct("B-10001")).thenReturn(List.of(ModernFixtures.account()));

        assertThat(provider.getAllBorrowers()).singleElement()
                .satisfies(dto -> assertThat(dto.getLoans()).isNull());
        BorrowerDto detail = provider.findBorrower("B-10001").orElseThrow();
        assertThat(detail.getLoans()).hasSize(1);
        assertThat(provider.findBorrower("B-404")).isEmpty();
    }

    @Test
    void readsPayments() {
        when(payments.findByLoanAccountNumberOrderByPaymentDateDesc("LN-2019-00142"))
                .thenReturn(List.of(ModernFixtures.payment()));
        assertThat(provider.getPaymentsByLoan("LN-2019-00142")).singleElement()
                .satisfies(dto -> assertThat(dto.getPaymentId()).isEqualTo("PMT-2025120001"));
        assertThat(provider.getPaymentsByLoan("unknown")).isEmpty();
    }
}
