package com.workshop.loanservice.service.provider;

import com.workshop.loanservice.dto.BorrowerDto;
import com.workshop.loanservice.dto.LoanSummaryDto;
import com.workshop.loanservice.dto.PaymentDto;
import com.workshop.loanservice.entity.modern.Borrower;
import com.workshop.loanservice.entity.modern.LoanAccount;
import com.workshop.loanservice.entity.modern.LoanStatus;
import com.workshop.loanservice.entity.modern.Payment;
import com.workshop.loanservice.entity.modern.PaymentStatus;
import com.workshop.loanservice.entity.modern.PaymentType;
import com.workshop.loanservice.entity.modern.PropertyType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ModernDtoMapperTest {

    private final ModernDtoMapper mapper = new ModernDtoMapper();

    @Test
    void mapsLoanSummary() {
        LoanSummaryDto dto = mapper.toLoanSummary(ModernFixtures.account());

        assertThat(dto.getLoanAccountNumber()).isEqualTo("LN-2019-00142");
        assertThat(dto.getBorrowerName()).isEqualTo("James Mitchell");
        assertThat(dto.getProductDescription()).isEqualTo("30-Year Fixed Rate Mortgage");
        assertThat(dto.getOriginalAmount()).isEqualTo(new BigDecimal("285000.00"));
        assertThat(dto.getCurrentBalance()).isEqualTo(new BigDecimal("271432.56"));
        assertThat(dto.getInterestRate()).isEqualTo(new BigDecimal("4.750"));
        assertThat(dto.getMonthlyPayment()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(dto.getStatus()).isEqualTo("Active");
        assertThat(dto.getOriginationDate()).isEqualTo("02/15/2019");
        assertThat(dto.getPropertyAddress()).isEqualTo("742 Elm Street, Springfield, IL 62701");
        assertThat(dto.getPropertyType()).isEqualTo("Single Family Residence");
    }

    @Test
    void loanSummaryNullsFollowLegacyConventions() {
        LoanAccount account = ModernFixtures.account();
        account.setOriginalAmount(null);
        account.setCurrentBalance(null);
        account.setInterestRate(null);
        account.setMonthlyPayment(null);
        account.setStatus(null);
        account.setOriginationDate(null);
        account.setPropertyType(null);

        LoanSummaryDto dto = mapper.toLoanSummary(account);

        assertThat(dto.getOriginalAmount()).isEqualTo(BigDecimal.ZERO);
        assertThat(dto.getInterestRate()).isEqualTo(BigDecimal.ZERO);
        assertThat(dto.getStatus()).isEqualTo("Unknown");
        assertThat(dto.getPropertyType()).isEqualTo("Unknown");
        assertThat(dto.getOriginationDate()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"ACTIVE, Active", "CLOSED, Closed", "DEFAULT, Default", "FORBEARANCE, Forbearance"})
    void loanStatusDisplayStrings(LoanStatus status, String expected) {
        LoanAccount account = ModernFixtures.account();
        account.setStatus(status);
        assertThat(mapper.toLoanSummary(account).getStatus()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"SINGLE_FAMILY, Single Family Residence", "CONDOMINIUM, Condominium",
            "MULTI_FAMILY, Multi-Family Residence", "TOWNHOUSE, Townhouse"})
    void propertyTypeDisplayStrings(PropertyType type, String expected) {
        LoanAccount account = ModernFixtures.account();
        account.setPropertyType(type);
        assertThat(mapper.toLoanSummary(account).getPropertyType()).isEqualTo(expected);
    }

    @Test
    void mapsBorrowerWithAndWithoutMiddleInitial() {
        BorrowerDto dto = mapper.toBorrowerDto(ModernFixtures.borrower());
        assertThat(dto.getId()).isEqualTo("B-10001");
        assertThat(dto.getFullName()).isEqualTo("James R. Mitchell");
        assertThat(dto.getEmail()).isEqualTo("james@example.com");
        assertThat(dto.getPhone()).isEqualTo("217-555-0142");
        assertThat(dto.getCity()).isEqualTo("Springfield");
        assertThat(dto.getState()).isEqualTo("IL");
        assertThat(dto.getCreditScore()).isEqualTo(742);
        assertThat(dto.getEmploymentStatus()).isEqualTo("EMPLOYED");
        assertThat(dto.getLoans()).isNull();

        Borrower noMiddle = ModernFixtures.borrower();
        noMiddle.setMiddleInitial(null);
        assertThat(mapper.toBorrowerDto(noMiddle).getFullName()).isEqualTo("James Mitchell");
    }

    @Test
    void mapsPayment() {
        PaymentDto dto = mapper.toPaymentDto(ModernFixtures.payment());
        assertThat(dto.getPaymentId()).isEqualTo("PMT-2025120001");
        assertThat(dto.getLoanAccountNumber()).isEqualTo("LN-2019-00142");
        assertThat(dto.getPaymentDate()).isEqualTo("12/15/2025");
        assertThat(dto.getTotalAmount()).isEqualTo(new BigDecimal("1487.02"));
        assertThat(dto.getPrincipalAmount()).isEqualTo(new BigDecimal("456.78"));
        assertThat(dto.getInterestAmount()).isEqualTo(new BigDecimal("1074.69"));
        assertThat(dto.getEscrowAmount()).isEqualTo(new BigDecimal("355.55"));
        assertThat(dto.getLateFee()).isEqualTo(new BigDecimal("0.00"));
        assertThat(dto.getType()).isEqualTo("Regular");
        assertThat(dto.getStatus()).isEqualTo("Non-Sufficient Funds");
    }

    @ParameterizedTest
    @CsvSource({"REGULAR, POSTED, Regular, Posted", "EXTRA, REVERSED, Extra, Reversed",
            "PARTIAL, PENDING, Partial, Pending", "PREPAYMENT, NSF, Prepayment, Non-Sufficient Funds"})
    void paymentDisplayStrings(PaymentType type, PaymentStatus status, String typeText, String statusText) {
        Payment payment = ModernFixtures.payment();
        payment.setType(type);
        payment.setStatus(status);
        PaymentDto dto = mapper.toPaymentDto(payment);
        assertThat(dto.getType()).isEqualTo(typeText);
        assertThat(dto.getStatus()).isEqualTo(statusText);
    }

    @Test
    void paymentNullsFollowLegacyConventions() {
        Payment payment = ModernFixtures.payment();
        payment.setPrincipalAmount(null);
        payment.setLateFee(null);
        payment.setType(null);
        payment.setStatus(null);
        payment.setPaymentDate(null);
        PaymentDto dto = mapper.toPaymentDto(payment);
        assertThat(dto.getPrincipalAmount()).isEqualTo(BigDecimal.ZERO);
        assertThat(dto.getLateFee()).isEqualTo(BigDecimal.ZERO);
        assertThat(dto.getType()).isEqualTo("Unknown");
        assertThat(dto.getStatus()).isEqualTo("Unknown");
        assertThat(dto.getPaymentDate()).isNull();
    }
}
