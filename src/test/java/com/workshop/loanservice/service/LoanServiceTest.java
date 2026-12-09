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
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    void getPaymentsByLoan_normalizesExpandedTypeFiltersDatesAndMapsDtos() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));

        LegacyPayment dec = paymentEntity("PMT-2025120001", "12/15/2025", "1,487.02", "0.00", "REG", "PST");
        LegacyPayment oct = paymentEntity("PMT-2025100001", "10/15/2025", "1,487.02", "0.00", "REG", "PST");
        when(paymentRepository.findByLoanAccountNumberAndTypeCode("LN-2019-00142", "REG"))
                .thenReturn(List.of(dec, oct));

        Page<PaymentDto> result = loanService.getPaymentsByLoan(
                "LN-2019-00142",
                LocalDate.of(2025, 11, 1),
                LocalDate.of(2025, 12, 31),
                "Regular",
                PageRequest.of(0, 5));

        verify(paymentRepository).findByLoanAccountNumberAndTypeCode("LN-2019-00142", "REG");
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
    }

    @Test
    void getPaymentsByLoan_acceptsLegacyTypeCode() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));
        when(paymentRepository.findByLoanAccountNumberAndTypeCode("LN-2019-00142", "EXT"))
                .thenReturn(List.of());

        loanService.getPaymentsByLoan("LN-2019-00142", null, null, "EXT", PageRequest.of(0, 10));

        verify(paymentRepository).findByLoanAccountNumberAndTypeCode("LN-2019-00142", "EXT");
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
    void getPaymentsByLoan_defaultSortOrdersDatesChronologicallyAcrossYears() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));
        LegacyPayment dec2025 = paymentEntity("PMT-2025120001", "12/15/2025", "1,487.02", "0.00", "REG", "PST");
        LegacyPayment jan2026 = paymentEntity("PMT-2026010001", "01/15/2026", "1,487.02", "0.00", "REG", "PST");
        when(paymentRepository.findByLoanAccountNumber("LN-2019-00142"))
                .thenReturn(List.of(dec2025, jan2026));

        Page<PaymentDto> firstPage = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 1));

        assertThat(firstPage.getTotalElements()).isEqualTo(2);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.getContent()).extracting(PaymentDto::getPaymentId)
                .containsExactly("PMT-2026010001");
    }

    @Test
    void getPaymentsByLoan_sortsByDtoFieldsAndNumericAmounts() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));
        LegacyPayment fee105 = paymentEntity("PMT-B", "12/15/2025", "1,487.02", "105.00", "EXT", "PND");
        LegacyPayment fee95 = paymentEntity("PMT-A", "11/15/2025", "950.00", "95.00", "REG", "PST");
        when(paymentRepository.findByLoanAccountNumber("LN-2019-00142"))
                .thenReturn(List.of(fee105, fee95));

        Page<PaymentDto> byLateFee = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "lateFee")));
        assertThat(byLateFee.getContent()).extracting(PaymentDto::getPaymentId)
                .containsExactly("PMT-A", "PMT-B");

        Page<PaymentDto> byPaymentId = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "paymentId")));
        assertThat(byPaymentId.getContent()).extracting(PaymentDto::getPaymentId)
                .containsExactly("PMT-B", "PMT-A");

        Page<PaymentDto> byType = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "type")));
        assertThat(byType.getContent()).extracting(PaymentDto::getType)
                .containsExactly("Extra", "Regular");

        Page<PaymentDto> byStatus = loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "status")));
        assertThat(byStatus.getContent()).extracting(PaymentDto::getStatus)
                .containsExactly("Pending", "Posted");
    }

    @Test
    void getPaymentsByLoan_unsupportedSortProperty_throwsIllegalArgumentException() {
        when(loanAccountRepository.findById("LN-2019-00142")).thenReturn(Optional.of(new LegacyLoanAccount()));

        assertThatThrownBy(() -> loanService.getPaymentsByLoan(
                "LN-2019-00142", null, null, null, PageRequest.of(0, 10, Sort.by("unknownField"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unsupported sort property: unknownField");
    }

    private LegacyPayment paymentEntity(
            String seqNbr, String date, String total, String lateFee, String typeCode, String statusCode) {
        LegacyPayment pmt = new LegacyPayment();
        pmt.setPaymentSequenceNumber(seqNbr);
        pmt.setLoanAccountNumber("LN-2019-00142");
        pmt.setPaymentDate(date);
        pmt.setTotalAmount(total);
        pmt.setPrincipalAmount("456.78");
        pmt.setInterestAmount("1,074.69");
        pmt.setEscrowAmount("355.55");
        pmt.setLateFee(lateFee);
        pmt.setTypeCode(typeCode);
        pmt.setStatusCode(statusCode);
        return pmt;
    }
}
