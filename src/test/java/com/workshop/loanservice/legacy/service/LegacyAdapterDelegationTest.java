package com.workshop.loanservice.legacy.service;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** The adapter is a pure pass-through: same arguments once, same result object, same exception. */
class LegacyAdapterDelegationTest {

    private final LoanService legacy = mock(LoanService.class);
    private final LegacyLoanServiceAdapter adapter = new LegacyLoanServiceAdapter(legacy);

    @Test
    void getAllLoans() {
        List<LoanSummaryDto> result = List.of(mock(LoanSummaryDto.class));
        when(legacy.getAllLoans()).thenReturn(result);

        assertThat(adapter.getAllLoans()).isSameAs(result);
        verify(legacy).getAllLoans();
        verifyNoMoreInteractions(legacy);
    }

    @Test
    void getLoanById() {
        LoanSummaryDto result = mock(LoanSummaryDto.class);
        when(legacy.getLoanById("LN-1")).thenReturn(result);

        assertThat(adapter.getLoanById("LN-1")).isSameAs(result);
        verify(legacy).getLoanById("LN-1");
        verifyNoMoreInteractions(legacy);
    }

    @Test
    void getAllBorrowers() {
        List<BorrowerDto> result = List.of(mock(BorrowerDto.class));
        when(legacy.getAllBorrowers()).thenReturn(result);

        assertThat(adapter.getAllBorrowers()).isSameAs(result);
        verify(legacy).getAllBorrowers();
        verifyNoMoreInteractions(legacy);
    }

    @Test
    void getBorrowerById() {
        BorrowerDto result = mock(BorrowerDto.class);
        when(legacy.getBorrowerById("B-1")).thenReturn(result);

        assertThat(adapter.getBorrowerById("B-1")).isSameAs(result);
        verify(legacy).getBorrowerById("B-1");
        verifyNoMoreInteractions(legacy);
    }

    @Test
    void getPaymentsByLoan() {
        List<PaymentDto> result = List.of(mock(PaymentDto.class));
        when(legacy.getPaymentsByLoan("LN-1")).thenReturn(result);

        assertThat(adapter.getPaymentsByLoan("LN-1")).isSameAs(result);
        verify(legacy).getPaymentsByLoan("LN-1");
        verifyNoMoreInteractions(legacy);
    }

    @Test
    void exceptionsPassThroughUnchanged() {
        RuntimeException loanNotFound = new RuntimeException("Loan not found: LN-X");
        RuntimeException borrowerNotFound = new RuntimeException("Borrower not found: B-X");
        when(legacy.getLoanById("LN-X")).thenThrow(loanNotFound);
        when(legacy.getBorrowerById("B-X")).thenThrow(borrowerNotFound);

        assertThatThrownBy(() -> adapter.getLoanById("LN-X")).isSameAs(loanNotFound);
        assertThatThrownBy(() -> adapter.getBorrowerById("B-X")).isSameAs(borrowerNotFound);
    }
}
