package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.LegacyBorrower;
import com.workshop.loanservice.entity.LegacyLoanAccount;
import com.workshop.loanservice.entity.LegacyLoanProduct;
import com.workshop.loanservice.entity.LegacyPayment;
import com.workshop.loanservice.repository.LegacyBorrowerRepository;
import com.workshop.loanservice.repository.LegacyLoanAccountRepository;
import com.workshop.loanservice.repository.LegacyLoanProductRepository;
import com.workshop.loanservice.repository.LegacyPaymentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LegacyLoanDataProviderTest {

    private final LegacyBorrowerRepository borrowers = mock(LegacyBorrowerRepository.class);
    private final LegacyLoanAccountRepository accounts = mock(LegacyLoanAccountRepository.class);
    private final LegacyLoanProductRepository products = mock(LegacyLoanProductRepository.class);
    private final LegacyPaymentRepository payments = mock(LegacyPaymentRepository.class);
    private final LegacyLoanDataProvider provider = new LegacyLoanDataProvider(borrowers, accounts, products, payments);

    private static LegacyLoanAccount account(String status, String propertyType) {
        LegacyLoanAccount a = new LegacyLoanAccount();
        a.setLoanAccountNumber("LN-1");
        a.setBorrowerId("B-1");
        a.setBorrowerFirstName("James");
        a.setBorrowerLastName("Mitchell");
        a.setProductCode("FXD30");
        a.setOriginalAmount("285,000");
        a.setCurrentBalance("271,432.56");
        a.setInterestRate(" 4.750 ");
        a.setMonthlyPayment("1,487.02");
        a.setStatusCode(status);
        a.setOriginationDate("02/15/2019");
        a.setPropertyAddress("742 Elm Street");
        a.setPropertyCity("Springfield");
        a.setPropertyState("IL");
        a.setPropertyZip("62701");
        a.setPropertyType(propertyType);
        return a;
    }

    private static LegacyLoanProduct product() {
        LegacyLoanProduct p = new LegacyLoanProduct();
        p.setProductCode("FXD30");
        p.setDescription("30-Year Fixed Rate Mortgage");
        return p;
    }

    private static LegacyPayment payment(String type, String status) {
        LegacyPayment p = new LegacyPayment();
        p.setPaymentSequenceNumber("PMT-1");
        p.setLoanAccountNumber("LN-1");
        p.setPaymentDate("12/15/2025");
        p.setTotalAmount("1,487.02");
        p.setPrincipalAmount("");
        p.setLateFee(null);
        p.setTypeCode(type);
        p.setStatusCode(status);
        return p;
    }

    @Test
    void translatesLegacyLoanStrings() {
        when(products.findAll()).thenReturn(List.of(product()));
        when(accounts.findAll()).thenReturn(List.of(account("ACT", "SFR")));

        LoanSummaryDto dto = provider.getAllLoans().get(0);

        assertThat(provider.name()).isEqualTo("legacy");
        assertThat(dto.getBorrowerName()).isEqualTo("James Mitchell");
        assertThat(dto.getProductDescription()).isEqualTo("30-Year Fixed Rate Mortgage");
        assertThat(dto.getOriginalAmount()).isEqualTo(new BigDecimal("285000"));
        assertThat(dto.getInterestRate()).isEqualTo(new BigDecimal("4.750"));
        assertThat(dto.getStatus()).isEqualTo("Active");
        assertThat(dto.getPropertyType()).isEqualTo("Single Family Residence");
        assertThat(dto.getPropertyAddress()).isEqualTo("742 Elm Street, Springfield, IL 62701");
    }

    @ParameterizedTest
    @CsvSource(value = {"ACT|SFR|Active|Single Family Residence", "CLO|CND|Closed|Condominium",
            "DFT|MFR|Default|Multi-Family Residence", "FRB|TWN|Forbearance|Townhouse",
            "ZZZ|QQQ|ZZZ|QQQ", "null|null|Unknown|Unknown"}, delimiter = '|', nullValues = "null")
    void expandsLoanCodes(String status, String propertyType, String statusText, String propertyText) {
        LegacyLoanAccount account = account(status, propertyType);
        account.setOriginalAmount(null);
        when(accounts.findById("LN-1")).thenReturn(Optional.of(account));
        when(products.findById("FXD30")).thenReturn(Optional.empty());

        LoanSummaryDto dto = provider.findLoan("LN-1").orElseThrow();

        assertThat(dto.getStatus()).isEqualTo(statusText);
        assertThat(dto.getPropertyType()).isEqualTo(propertyText);
        assertThat(dto.getProductDescription()).isEqualTo("FXD30");
        assertThat(dto.getOriginalAmount()).isEqualTo(BigDecimal.ZERO);
    }

    @Test
    void unknownLoanIsEmpty() {
        when(accounts.findById("nope")).thenReturn(Optional.empty());
        assertThat(provider.findLoan("nope")).isEmpty();
    }

    @Test
    void translatesBorrowers() {
        LegacyBorrower b = new LegacyBorrower();
        b.setBorrowerId("B-1");
        b.setFirstName("James");
        b.setMiddleInitial("R");
        b.setLastName("Mitchell");
        b.setCreditScore(" 742 ");
        LegacyBorrower noMiddle = new LegacyBorrower();
        noMiddle.setBorrowerId("B-2");
        noMiddle.setFirstName("Ana");
        noMiddle.setLastName("Lee");
        when(borrowers.findAll()).thenReturn(List.of(b, noMiddle));
        when(borrowers.findById("B-1")).thenReturn(Optional.of(b));
        when(products.findAll()).thenReturn(List.of(product()));
        when(accounts.findByBorrowerId("B-1")).thenReturn(List.of(account("ACT", "SFR")));

        List<BorrowerDto> all = provider.getAllBorrowers();
        assertThat(all).extracting(BorrowerDto::getFullName).containsExactly("James R. Mitchell", "Ana Lee");
        assertThat(all).extracting(BorrowerDto::getCreditScore).containsExactly(742, null);
        assertThat(provider.findBorrower("B-1").orElseThrow().getLoans()).hasSize(1);
        assertThat(provider.findBorrower("B-404")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(value = {"REG|PST|Regular|Posted", "EXT|REV|Extra|Reversed", "PRT|NSF|Partial|Non-Sufficient Funds",
            "PRE|PND|Prepayment|Pending", "XX|YY|XX|YY", "null|null|Unknown|Unknown"},
            delimiter = '|', nullValues = "null")
    void translatesPayments(String type, String status, String typeText, String statusText) {
        when(payments.findByLoanAccountNumberOrderByPaymentDateDesc("LN-1")).thenReturn(List.of(payment(type, status)));

        PaymentDto dto = provider.getPaymentsByLoan("LN-1").get(0);

        assertThat(dto.getType()).isEqualTo(typeText);
        assertThat(dto.getStatus()).isEqualTo(statusText);
        assertThat(dto.getTotalAmount()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(dto.getPrincipalAmount()).isEqualTo(BigDecimal.ZERO);
        assertThat(dto.getLateFee()).isEqualTo(BigDecimal.ZERO);
    }
}
