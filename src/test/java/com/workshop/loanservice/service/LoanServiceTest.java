package com.workshop.loanservice.service;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.exception.LoanNotFoundException;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanServiceTest {

    @Mock
    private LegacyBorrowerRepository borrowerRepository;

    @Mock
    private LegacyLoanAccountRepository loanAccountRepository;

    @Mock
    private LegacyLoanProductRepository loanProductRepository;

    @Mock
    private LegacyPaymentRepository paymentRepository;

    @InjectMocks
    private LoanService loanService;

    @Test
    void getPaymentsByLoan_unknownLoan_throwsLoanNotFoundException() {
        when(loanAccountRepository.findById("LN-MISSING")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> loanService.getPaymentsByLoan("LN-MISSING", null, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(LoanNotFoundException.class)
                .hasMessage("Loan not found: LN-MISSING");

        verifyNoInteractions(paymentRepository);
    }

    @Test
    void getPaymentsByLoan_normalizesExpandedTypeAndMapsDtos() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));

        LegacyPayment entity = samplePaymentEntity();
        Pageable requested = PageRequest.of(0, 5);
        when(paymentRepository.findFilteredPayments(
                eq("LN-2019-00142"), eq("REG"), eq("2025-11-01"), eq("2025-12-31"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity), requested, 1));

        Page<PaymentDto> result = loanService.getPaymentsByLoan(
                "LN-2019-00142",
                LocalDate.of(2025, 11, 1),
                LocalDate.of(2025, 12, 31),
                "Regular",
                requested);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent()).hasSize(1);
        PaymentDto dto = result.getContent().get(0);
        assertThat(dto.getPaymentId()).isEqualTo("PMT-2025120001");
        assertThat(dto.getLoanAccountNumber()).isEqualTo("LN-2019-00142");
        assertThat(dto.getPaymentDate()).isEqualTo("12/15/2025");
        assertThat(dto.getTotalAmount()).isEqualByComparingTo(new BigDecimal("1487.02"));
        assertThat(dto.getPrincipalAmount()).isEqualByComparingTo(new BigDecimal("456.78"));
        assertThat(dto.getInterestAmount()).isEqualByComparingTo(new BigDecimal("1074.69"));
        assertThat(dto.getEscrowAmount()).isEqualByComparingTo(new BigDecimal("355.55"));
        assertThat(dto.getLateFee()).isEqualByComparingTo(new BigDecimal("0.00"));
        assertThat(dto.getType()).isEqualTo("Regular");
        assertThat(dto.getStatus()).isEqualTo("Posted");

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(paymentRepository).findFilteredPayments(
                eq("LN-2019-00142"), eq("REG"), eq("2025-11-01"), eq("2025-12-31"), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "paymentDate"));
    }

    @Test
    void getPaymentsByLoan_acceptsLegacyTypeCode() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));
        when(paymentRepository.findFilteredPayments(eq("LN-2019-00142"), eq("EXT"), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(Page.empty());

        loanService.getPaymentsByLoan("LN-2019-00142", null, null, "EXT", PageRequest.of(0, 10));

        verify(paymentRepository).findFilteredPayments(eq("LN-2019-00142"), eq("EXT"), isNull(), isNull(), any(Pageable.class));
    }

    @Test
    void getPaymentsByLoan_invalidType_throwsIllegalArgumentException() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));

        assertThatThrownBy(() -> loanService.getPaymentsByLoan("LN-2019-00142", null, null, "INVALID", PageRequest.of(0, 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown payment type: INVALID");

        verifyNoInteractions(paymentRepository);
    }

    @Test
    void getPaymentsByLoan_preservesExplicitSort() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));
        Sort customSort = Sort.by(Sort.Direction.ASC, "paymentDate");
        Pageable customPageable = PageRequest.of(1, 5, customSort);
        when(paymentRepository.findFilteredPayments(eq("LN-2019-00142"), isNull(), isNull(), isNull(), eq(customPageable)))
                .thenReturn(Page.empty(customPageable));

        loanService.getPaymentsByLoan("LN-2019-00142", null, null, null, customPageable);

        verify(paymentRepository).findFilteredPayments(eq("LN-2019-00142"), isNull(), isNull(), isNull(), eq(customPageable));
    }

    private LegacyPayment samplePaymentEntity() {
        LegacyPayment pmt = new LegacyPayment();
        pmt.setPaymentSequenceNumber("PMT-2025120001");
        pmt.setLoanAccountNumber("LN-2019-00142");
        pmt.setPaymentDate("12/15/2025");
        pmt.setTotalAmount("1,487.02");
        pmt.setPrincipalAmount("456.78");
        pmt.setInterestAmount("1,074.69");
        pmt.setEscrowAmount("355.55");
        pmt.setLateFee("0.00");
        pmt.setTypeCode("REG");
        pmt.setStatusCode("PST");
        return pmt;
    }
}
