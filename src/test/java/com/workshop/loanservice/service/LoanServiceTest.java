package com.workshop.loanservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.exception.ResourceNotFoundException;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoanServiceTest {

  @Mock private LegacyBorrowerRepository borrowerRepository;
  @Mock private LegacyLoanAccountRepository loanAccountRepository;
  @Mock private LegacyLoanProductRepository loanProductRepository;
  @Mock private LegacyPaymentRepository paymentRepository;

  private LoanService loanService;

  @BeforeEach
  void setUp() {
    loanService =
        new LoanService(
            borrowerRepository, loanAccountRepository, loanProductRepository, paymentRepository);
  }

  @Test
  void getLoanByIdThrowsResourceNotFoundExceptionWhenMissing() {
    when(loanAccountRepository.findById("LN-MISSING")).thenReturn(Optional.empty());

    ResourceNotFoundException ex =
        assertThrows(ResourceNotFoundException.class, () -> loanService.getLoanById("LN-MISSING"));
    assertEquals("Loan not found: LN-MISSING", ex.getMessage());
  }

  @Test
  void getBorrowerByIdThrowsResourceNotFoundExceptionWhenMissing() {
    when(borrowerRepository.findById("BRW-MISSING")).thenReturn(Optional.empty());

    ResourceNotFoundException ex =
        assertThrows(
            ResourceNotFoundException.class, () -> loanService.getBorrowerById("BRW-MISSING"));
    assertEquals("Borrower not found: BRW-MISSING", ex.getMessage());
  }

  @Test
  void getPaymentsByLoanThrowsResourceNotFoundExceptionWhenLoanMissing() {
    when(loanAccountRepository.existsById("LN-MISSING")).thenReturn(false);

    ResourceNotFoundException ex =
        assertThrows(
            ResourceNotFoundException.class, () -> loanService.getPaymentsByLoan("LN-MISSING"));
    assertEquals("Loan not found: LN-MISSING", ex.getMessage());
    verifyNoInteractions(paymentRepository);
  }

  @Test
  void getPaymentsByLoanReturnsPaymentsWhenLoanExists() {
    LegacyPayment payment = new LegacyPayment();
    payment.setPaymentSequenceNumber("PMT-1");
    payment.setLoanAccountNumber("LN-100234");
    payment.setPaymentDate("2025-01-01");
    payment.setTotalAmount("1,500.00");
    payment.setPrincipalAmount("500.00");
    payment.setInterestAmount("800.00");
    payment.setEscrowAmount("200.00");
    payment.setLateFee("0.00");
    payment.setTypeCode("REG");
    payment.setStatusCode("PST");

    when(loanAccountRepository.existsById("LN-100234")).thenReturn(true);
    when(paymentRepository.findByLoanAccountNumberOrderByPaymentDateDesc("LN-100234"))
        .thenReturn(List.of(payment));

    List<PaymentDto> results = loanService.getPaymentsByLoan("LN-100234");
    assertEquals(1, results.size());
    assertEquals("PMT-1", results.get(0).getPaymentId());
    assertEquals("Regular", results.get(0).getType());
    assertEquals("Posted", results.get(0).getStatus());
  }
}
