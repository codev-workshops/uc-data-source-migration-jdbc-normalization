package com.workshop.loanservice.service;

import com.workshop.loanservice.config.AppProperties;
import com.workshop.loanservice.config.DataSourceMode;
import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.service.provider.LegacyLoanDataProvider;
import com.workshop.loanservice.service.provider.ModernLoanDataProvider;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LoanServiceTest {

    private final AppProperties properties = new AppProperties();
    private final LegacyLoanDataProvider legacy = mock(LegacyLoanDataProvider.class);
    private final ModernLoanDataProvider modern = mock(ModernLoanDataProvider.class);
    private final DualReadComparator comparator = new DualReadComparator();
    private final LoanService service = new LoanService(properties, legacy, modern, comparator);

    private static LoanSummaryDto loan(String amount) {
        LoanSummaryDto dto = new LoanSummaryDto();
        dto.setLoanAccountNumber("LN-1");
        dto.setOriginalAmount(new BigDecimal(amount));
        return dto;
    }

    @Test
    void defaultModeIsLegacy() {
        when(legacy.getAllLoans()).thenReturn(List.of(loan("1")));
        assertThat(service.mode()).isEqualTo(DataSourceMode.LEGACY);
        assertThat(service.getAllLoans()).hasSize(1);
        verifyNoInteractions(modern);
    }

    @Test
    void modernModeReadsOnlyModern() {
        properties.getDatasource().setMode(DataSourceMode.MODERN);
        when(modern.getAllBorrowers()).thenReturn(List.of(new BorrowerDto()));
        when(modern.getPaymentsByLoan("LN-1")).thenReturn(List.of(new PaymentDto()));
        when(modern.findBorrower("B-1")).thenReturn(Optional.of(new BorrowerDto()));
        when(modern.findLoan("LN-1")).thenReturn(Optional.of(loan("1")));

        assertThat(service.getAllBorrowers()).hasSize(1);
        assertThat(service.getPaymentsByLoan("LN-1")).hasSize(1);
        assertThat(service.getBorrowerById("B-1")).isNotNull();
        assertThat(service.getLoanById("LN-1").getLoanAccountNumber()).isEqualTo("LN-1");
        verifyNoInteractions(legacy);
    }

    @Test
    void unknownIdsThrowNotFound() {
        when(legacy.findLoan("nope")).thenReturn(Optional.empty());
        when(legacy.findBorrower("nope")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getLoanById("nope")).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Loan not found: nope");
        assertThatThrownBy(() -> service.getBorrowerById("nope")).isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Borrower not found: nope")
                .satisfies(e -> {
                    assertThat(((ResourceNotFoundException) e).getResource()).isEqualTo("Borrower");
                    assertThat(((ResourceNotFoundException) e).getId()).isEqualTo("nope");
                });
    }

    @Test
    void dualReadServesLegacyAndComparesModern() {
        properties.getDatasource().setMode(DataSourceMode.DUAL_READ);
        when(legacy.findLoan("LN-1")).thenReturn(Optional.of(loan("285000")));
        when(modern.findLoan("LN-1")).thenReturn(Optional.of(loan("285000.00")));

        LoanSummaryDto served = service.getLoanById("LN-1");

        assertThat(served.getOriginalAmount()).isEqualTo(new BigDecimal("285000"));
        assertThat(comparator.comparisons()).isEqualTo(1);
        assertThat(comparator.mismatches()).isZero();
    }

    @Test
    void dualReadCountsMismatchesAndSurvivesModernFailures() {
        properties.getDatasource().setMode(DataSourceMode.DUAL_READ);
        when(legacy.getAllLoans()).thenReturn(List.of(loan("1")));
        when(modern.getAllLoans()).thenReturn(List.of(loan("2")));
        when(legacy.getAllBorrowers()).thenReturn(List.of());
        when(modern.getAllBorrowers()).thenThrow(new IllegalStateException("modern db down"));

        assertThat(service.getAllLoans()).extracting(LoanSummaryDto::getOriginalAmount)
                .containsExactly(BigDecimal.ONE);
        assertThat(service.getAllBorrowers()).isEmpty();
        assertThat(comparator.mismatches()).isEqualTo(1);
        verify(legacy, never()).getPaymentsByLoan("x");
    }
}
